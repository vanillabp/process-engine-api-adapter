#!/usr/bin/env bash
#
# Runs the weekly load run of this adapter: the fixed work of the platform's load run, against
# the in-memory mock of the Process-Engine-API, once with the adapter of this commit and once
# with a baseline. It appends one row to the record and redraws the graph.
#
#   bin/load-run.sh --baseline <git ref> --record-dir <dir> [options]
#
# Options:
#   --baseline <ref>      the commit or tag to compare with (required). The weekly workflow
#                         takes the newest release tag, or its pinned commit while there is
#                         none
#   --record-dir <dir>    where spring-boot.csv lives, usually a clone of the wiki (required)
#   --work-dir <dir>      where builds, Maven repositories and rounds go (default: target/load-run)
#   --rounds <n>          rounds per side, at least five (default: 5)
#   --workflows <n>       the first size of the live set; the timed work is ten times as much
#                         (default: 100)
#   --counting-workflows <n>  the small work which warms up and counts statements (default: 20)
#   --maven-args "<args>" passed to every Maven call, e.g. "-s .github/maven/settings.xml"
#   --seed-repository <dir>  a Maven repository both private repositories start as a copy
#                         of, so third-party artifacts are not downloaded twice. Leave the
#                         snapshots of VanillaBP out of it, or the two sides may mix
#
# Needs a JDK 21 or newer, curl, unzip and git. No Docker: the BPMS is the in-memory mock of
# this repository, and the outbox runs on the in-memory H2 database the integration tests of
# this repository use.
#
# This adapter has no release yet, so the baseline is a commit or a tag of this repository,
# as in the platform's load run. It is built from its own checkout into a Maven repository of
# its own. The candidate is this commit, installed into another one. Both carry the same
# snapshot version, so the two repositories must never mix. The application in load-test is
# the same for both: it is built twice from this commit and differs only in the adapter it
# gets, and with the adapter in the platform, the Process-Engine-API and the mock which come
# with it. Every round is a fresh JVM, so every round has a fresh mock on a fresh database.
# The rounds alternate between baseline and candidate, so a slow minute of the runner hits
# both.
#
# Exit codes: 0 green or a note, 2 red (the row is written all the same), 1 the run broke and
# wrote nothing. load-test/README.md says what to look at when it turns red.

set -euo pipefail
# With CDPATH set, 'cd' prints the directory it went to, and "$(cd dir && pwd)" below would
# hold two lines
unset CDPATH

baseline=""
record_dir=""
work_dir="target/load-run"
rounds=5
workflows=100
counting_workflows=20
maven_args=""
seed_repository=""

while [ $# -gt 0 ]; do
  case "$1" in
    --baseline) baseline="$2"; shift 2 ;;
    --record-dir) record_dir="$2"; shift 2 ;;
    --work-dir) work_dir="$2"; shift 2 ;;
    --rounds) rounds="$2"; shift 2 ;;
    --workflows) workflows="$2"; shift 2 ;;
    --counting-workflows) counting_workflows="$2"; shift 2 ;;
    --maven-args) maven_args="$2"; shift 2 ;;
    --seed-repository) seed_repository="$2"; shift 2 ;;
    *) echo "unknown option: $1" >&2; exit 1 ;;
  esac
done
if [ -z "$baseline" ] || [ -z "$record_dir" ]; then
  echo "usage: bin/load-run.sh --baseline <git ref> --record-dir <dir> [options]" >&2
  exit 1
fi
if [ "$rounds" -lt 5 ]; then
  echo "five rounds per side are the least the medians need, got $rounds" >&2
  exit 1
fi

root="$(git rev-parse --show-toplevel)"
cd "$root"
mkdir -p "$work_dir" "$record_dir"
work_dir="$(cd "$work_dir" && pwd)"
record_dir="$(cd "$record_dir" && pwd)"
platform=spring-boot
# the number of service tasks in load-test/src/main/resources/load/processes/LoadProcess.bpmn
service_tasks=3
candidate_commit="$(git rev-parse --short=12 HEAD)"
baseline_commit="$(git rev-parse --short=12 "$baseline^{commit}")"
runner="$(lscpu 2>/dev/null | sed -n 's/^Model name: *//p' | head -1)"
runner="${runner:-unknown}"
cores="$(nproc)"
date_of_run="$(date -u +%F)"

# shellcheck disable=SC2086 # the Maven arguments are meant to split
mvn_quiet() {
  "${MVN:-mvn}" --batch-mode --no-transfer-progress $maven_args "$@"
}

# shellcheck disable=SC2086 # the Maven arguments are meant to split
evaluate() {
  local pom="$1" expression="$2"
  "${MVN:-mvn}" --batch-mode --quiet $maven_args -f "$pom" help:evaluate \
    -Dmaven.repo.local="$work_dir/m2-candidate" -Dexpression="$expression" -DforceStdout
}

if [ -n "$seed_repository" ] && [ -d "$seed_repository" ]; then
  for side in candidate baseline; do
    if [ ! -d "$work_dir/m2-$side" ]; then
      cp -R "$seed_repository" "$work_dir/m2-$side"
    fi
  done
fi

echo "=== candidate $candidate_commit, baseline $baseline ($baseline_commit)"

# the baseline: its own checkout, which goes away when the script ends
rm -rf "$work_dir/baseline-src"
git worktree prune
git worktree add --detach "$work_dir/baseline-src" "$baseline_commit" >/dev/null
trap 'git worktree remove --force "$work_dir/baseline-src" >/dev/null 2>&1 || true' EXIT

# What each side builds: its version, read from its own root POM, and the Spring Boot of
# this commit, which both sides run on. The Spring Boot module has that version, because only
# it imports the Spring Boot BOM. The Process-Engine-API version is read from each application
# below, because that is the one which answered.
version="$(evaluate "$root/pom.xml" project.version)"
baseline_version="$(evaluate "$work_dir/baseline-src/pom.xml" project.version)"
spring_boot="$(evaluate "$root/spring-boot/pom.xml" spring-boot.version)"
harness="$(evaluate "$root/load-test/pom.xml" load-harness.version)"

# Installs the adapter of the given checkout into the given repository. The mock comes with
# it, because the Spring Boot module depends on it.
install_adapter() {
  local checkout="$1" repository="$2"
  (cd "$checkout" \
    && mvn_quiet -Dmaven.repo.local="$repository" -pl spring-boot -am \
      -DskipTests -DskipITs -Dmaven.javadoc.skip=true install)
}
install_adapter "$root" "$work_dir/m2-candidate"
install_adapter "$work_dir/baseline-src" "$work_dir/m2-baseline"

# Builds the load application of THIS commit against the given adapter and copies it to the
# given file. The Spring Boot version is the one of this commit for both sides.
build_app() {
  local repository="$1" adapter="$2" target="$3"
  mvn_quiet -f "$root/load-test/pom.xml" -Dmaven.repo.local="$repository" \
    -Dload.adapter.version="$adapter" -Dspring-boot.version="$spring_boot" package
  mkdir -p "$(dirname "$target")"
  cp "$root/load-test/target/process-engine-api-load-test.jar" "$target"
}
build_app "$work_dir/m2-candidate" "$version" "$work_dir/apps/candidate.jar"
build_app "$work_dir/m2-baseline" "$baseline_version" "$work_dir/apps/baseline.jar"

# The version of a library which an application really got, read from the application itself.
# Each side brings the Process-Engine-API its adapter was built with.
library_of() {
  local jar="$1" library="$2"
  unzip -l "$jar" | sed -n "s|.*BOOT-INF/lib/$library-\([0-9][^/]*\)\.jar\$|\1|p" | head -1
}
# What answered on each side: the Process-Engine-API, and that it was the mock of this
# repository and not an engine behind the API
api_candidate="$(library_of "$work_dir/apps/candidate.jar" process-engine-api)"
api_baseline="$(library_of "$work_dir/apps/baseline.jar" process-engine-api)"
mock_candidate="$(library_of "$work_dir/apps/candidate.jar" process-engine-api-mock)"
mock_baseline="$(library_of "$work_dir/apps/baseline.jar" process-engine-api-mock)"
h2_version="$(library_of "$work_dir/apps/candidate.jar" h2)"
if [ -z "$api_candidate" ] || [ -z "$api_baseline" ] || [ -z "$mock_candidate" ] \
  || [ -z "$mock_baseline" ] || [ -z "$h2_version" ]; then
  echo "could not read the Process-Engine-API, the mock or the database from the applications" >&2
  exit 1
fi
engine_candidate="process-engine-api $api_candidate / mock"
engine_baseline="process-engine-api $api_baseline / mock"
database="H2 $h2_version in memory"
echo "=== candidate: $engine_candidate, baseline: $engine_baseline, $database"

# the graph is drawn by the script of the platform, from the tag of the harness this
# application uses, so the graph and the record always come from the same release
graph_script="$work_dir/render-load-graph"
curl -fsSL "https://raw.githubusercontent.com/vanillabp/adapter-platform-integration/$harness/bin/render-load-graph" \
  -o "$graph_script"

# A round is a JVM of its own. The mock and its H2 database live inside it, so nothing of
# the round before, neither an instance nor a task nor an outbox entry, is left over.
run_round() {
  local side="$1" round="$2"
  local directory="$work_dir/rounds/$platform/$side"
  mkdir -p "$directory"
  echo "--- $side, round $round"
  # the same heap for every round and both sides, so a difference is not the JVM's choice
  local status=0
  java -Xms1g -Xmx1g -jar "$work_dir/apps/$side.jar" \
    --load.output="$directory/round-$round.properties" --load.workflows="$workflows" \
    --load.counting-workflows="$counting_workflows" --load.service-tasks="$service_tasks" \
    > "$directory/round-$round.log" 2>&1 || status=$?
  if [ "$status" -ne 0 ]; then
    echo "round failed, see $directory/round-$round.log" >&2
    return 1
  fi
}

rm -rf "$work_dir/rounds"
for round in $(seq 1 "$rounds"); do
  # odd rounds start with the baseline, even rounds with the candidate
  if [ $((round % 2)) -eq 1 ]; then sides="baseline candidate"; else sides="candidate baseline"; fi
  for side in $sides; do
    run_round "$side" "$round"
  done
done

result=0
java -jar "$work_dir/apps/candidate.jar" record \
  --record "$record_dir/$platform.csv" --platform "$platform" \
  --baseline-rounds "$work_dir/rounds/$platform/baseline" \
  --candidate-rounds "$work_dir/rounds/$platform/candidate" \
  --date "$date_of_run" --candidate-commit "$candidate_commit" --baseline-ref "$baseline" \
  --runner "$runner" --cores "$cores" --workflows "$workflows" --service-tasks "$service_tasks" \
  --bpms-engine-baseline "$engine_baseline" --bpms-engine-candidate "$engine_candidate" \
  --bpms-database "$database" \
  --verdict "$work_dir/verdict-$platform.md" || result=$?
if [ -f "$record_dir/$platform.csv" ]; then
  java --source 21 "$graph_script" "$record_dir/$platform.csv" "$record_dir/$platform.svg" || result=1
fi
exit "$result"
