![Header](../readme/vanillabp-headline.png)

# The weekly load run

Once a week, this repository runs the fixed work of the
[platform's load run](https://github.com/vanillabp/adapter-platform-integration/blob/main/load-test/README.md)
against the in-memory mock of the Process-Engine-API. It runs it once with the adapter of the
current commit of `main` and once with a baseline, in the same job. It keeps the numbers, draws a
trend, and opens an issue when something moved. This page says what is different from the
platform's run, how to run it on your own machine, and what to look at when it turns red. What the
numbers mean is said once, on the platform's page.

1. [What it measures](#what-it-measures)<br>
   The fixed work of a round, and the numbers it records.
2. [What it may claim](#what-it-may-claim)<br>
   What the numbers say about this repository, and what they do not say.
3. [The parts](#the-parts)<br>
   The application, the script and the workflow which make up the run.
4. [Running it yourself](#running-it-yourself)<br>
   The command which runs it on your own machine.
5. [When it turns red](#when-it-turns-red)<br>
   What each reason in the issue means, and what to look at.
6. [What the weekly workflow needs](#what-the-weekly-workflow-needs)<br>
   Who starts the workflow, and what it needs to run.

## What it measures

The work is the platform's: every workflow starts, runs three service tasks, runs one task which the
application completes later, and ends with one message correlation. A round runs 20 workflows to warm
up and count statements, then 100, then 1000 which are timed. It runs on four slots, with four
workflows per slot at the same time. The round, the record and the verdict are those of
`io.vanillabp:load-harness`, the same artifact the platform publishes and uses.

What differs is the BPMS. In the platform's run a double answers at once, so that run says what
VanillaBP costs. Here the BPMS is `InMemoryProcessEngine` of the module `mock`, the same fake of the
Process-Engine-API the integration tests of this repository use. It answers at once as well and
keeps everything in memory. So of all the adapters, this run comes closest to the floor which the
platform measures, and it says what this adapter adds on top. That has four consequences:

- **The driver plays the engine around the mock.** A real engine runs the model by itself: after a
  start or a completion it delivers the next task. The mock runs no model, and a test delivers every
  task by hand. So `ReportingProcessEngine` reports every start, completion and correlation which
  reached the mock, and `MockLoadDriver` answers like an engine: it delivers the next task through
  the subscription the adapter opened. This is the loop the platform's driver closes around its
  double. The driver also does what the application does. It starts the workflows, completes the
  task which the application completes later, and correlates the message.
- **A workflow is done when its correlation reached the mock.** The Process-Engine-API does not tell
  a subscriber that an instance ended, so this adapter has no `@WorkflowEnded`. The platform's
  driver ends a workflow at the same point.
- **The mock forgets what a real engine does not keep.** It records every call for tests to assert,
  and it keeps every instance it started. `ReportingProcessEngine` forgets the recorded calls at
  once and ends an instance when its message is correlated. The driver clears the remaining records
  after each work. Without that, the round would measure these lists growing, and not the adapter.
- **The phase-two delay is not used.** The mock answers at once.

All four statement counts are counted as on the platform, `statements.task` too. The mock hands a
delivered task to the adapter on the thread which delivers it, and the adapter completes a service
task on that same thread. The mock has no database. So every counted statement is one of VanillaBP
or of this adapter.

This adapter has no release on Maven Central yet. So the baseline is a commit of this repository,
built from source in the same job, as in the platform's load run before its first release. The
workflow pins that commit in `PINNED_BASELINE`. Once a release exists, the newest release tag
replaces the pin without a change to the workflow. The application in this directory is built twice
from the same commit. It differs only in `load.adapter.version`, and with the adapter in the
platform, the Process-Engine-API and the mock which come with it. That is why `pom.xml` here has no
parent from this repository and no module of the root POM lists it: the root POM manages the
VanillaBP platform at the numbers of this commit, and under it the baseline would arrive with them.
So a normal build and the pull-request checks never build this application.

While both sides name the same platform snapshot, both get the snapshot of the day. Then the
difference between the two sides is a change of this repository and nothing else. A side which
names another platform version gets that one.

The database of the outbox is the in-memory H2 the integration tests of this repository use, so the
run needs no Docker. The aggregates live in memory, in `LoadAggregates` of the harness. Every round
runs in a fresh JVM, and with it on a fresh mock and a fresh database. The price of H2 is that it
answers faster than a database behind a network, so the times are shorter than in an application.
A time is only read as a ratio of the two sides, and both run on the same H2. The statement counts
are the same as on any other database.

Every row of the record names what answered on each side and the database (`bpms.engine.baseline`,
`bpms.engine.candidate`, `bpms.database`). What answered is written as, for example,
`process-engine-api 1.8 / mock`: the version of `dev.bpm-crafters.process-engine-api:process-engine-api`,
read from the application each side was built into, and the mock of this repository. A new API
version is a step in the graph, and without these columns nobody could tell it from a change of
ours. The harness has no option for columns of its own, so `RecordTheRun` lets the harness judge the
run and write its row into a copy of the record, and then appends that row with the three columns to
the record itself.

The configuration holds only keys which the baseline reads as well, because a key it does not know
ends its start.

## What it may claim

The run may claim how the numbers of this repository moved from week to week, and which gauge turns
first at which load. It may not claim anything about another repository. The platform's run and the
runs of the other adapters use the same work and the same record, but another BPMS. Two BPMS are not
comparable, and a table of their numbers side by side would be read as a ranking. So no page of this
repository puts them side by side.

## The parts

- `pom.xml` and `src` in this directory are the application. It is a Spring Boot application which
  reaches the platform in the same few lines as the platform's load application. It defines
  `ReportingProcessEngine` as a bean, so the mock which the adapter configures by default backs off.
  `LoadProcess.bpmn` is the platform's process as a model the adapter deploys.
- [`bin/load-run.sh`](../bin/load-run.sh) installs this commit and the baseline, builds the
  application against both, runs the rounds and appends one row to the record. It draws the graph
  with `bin/render-load-graph` of the platform, from the tag of the harness version, so the graph
  and the record come from the same release.
- The record is `load/spring-boot.csv` in the wiki, next to its graph. The page
  [Load measurement](https://github.com/vanillabp/process-engine-api-adapter/wiki/Load-measurement)
  shows the graph. `wiki/Load-measurement.md` in this directory is the first version of that page,
  which the workflow writes once.

Only Spring Boot is measured. Both platforms run the same core of this adapter, so a Quarkus
application would mostly measure the same code a second time. The Quarkus side is out of scope for
this run.

## Running it yourself

You need a JDK 21 or newer, Maven 3.9, curl, unzip and git. From the root of this repository:

```bash
bin/load-run.sh --baseline dcda76a0109bd158d2bec27cac5014bd60a1714d --record-dir target/load-record
```

Take the baseline from `PINNED_BASELINE` in `.github/workflows/load-run.yaml`, or the newest release
tag once there is one. Any commit or tag works. This checks the baseline out below `target/load-run`
and installs both sides into Maven repositories there, so your own `~/.m2` stays untouched. Then it
runs five rounds per side and writes `target/load-record/spring-boot.csv` and its graph. Expect a
few minutes. `--workflows 5 --counting-workflows 3` makes every work smaller, which is enough to see
whether the wiring holds and whether a statement count moved. `MVN=/path/to/mvn` takes another
Maven.

To run a single round against the adapter in your `~/.m2`:

```bash
mvn -pl spring-boot -am -DskipTests install
mvn -f load-test/pom.xml -Dload.adapter.version=2.0.1-SNAPSHOT package
java -jar load-test/target/process-engine-api-load-test.jar --load.output=round.properties
```

The keys of a round, `load.workflows`, `load.counting-workflows`, `load.timeout` and the others, are
described in `RoundSettings` of the harness. `load.service-tasks` has to stay 3, because that is
what the model holds.

The application is built against the mock of both sides. A change to a method of
`InMemoryProcessEngine` which `ReportingProcessEngine` or `MockLoadDriver` uses breaks the build of
the baseline's application. Then move the baseline past that change.

## When it turns red

The issue names the reasons and links the run. The rounds and the verdict are an artifact of that
run.

- **A statement count moved.** Somebody added or removed a statement in a start, a task, a
  completion or a correlation, in the adapter or in the platform it builds against. Run the same
  commit with `--workflows 5 --counting-workflows 3` and compare the counts with the row before. A
  new platform snapshot or a new Process-Engine-API on the candidate side is the first thing to look
  for. If the change is wanted, say so in the commit. The weekly run stays red until the baseline
  moves past it: to the next release tag, or, before the first release, to a new commit in
  `PINNED_BASELINE` of the workflow.
- **A number which has to be zero is not.** The current commit discarded or blocked an outbox entry,
  ran a handler twice, failed a delivery, or did not finish a workflow. The log of the round says
  which workflow. That is a defect, however fast the run was.
- **A time missed the threshold twice.** Look at the graph and at the row first. A new
  Process-Engine-API on one side is a step which is not ours. A step in this repository and in the
  platform at the same week, with a new runner model in the record, is the machine. Otherwise run
  both on your machine with `--rounds 9` to see whether it holds.

A week which proved nothing, because the run broke before it judged anything, gets an issue too. It
looks different from a red week on purpose.

## What the weekly workflow needs

The workflow `.github/workflows/load-run.yaml` runs on demand. It has no schedule of its own, because
GitHub starts the schedules of this organization late or not at all. `vanillabp/ops` starts it once a
week. It needs:

- the secrets `VANILLABP_USER_NAME` and `VANILLABP_USER_TOKEN`, which may push to the wiki. The token
  of a workflow run cannot write a wiki, not even the wiki of its own repository. Only the step
  which pushes sees them: the wiki is cloned without a token, so no build, application or
  downloaded script of the run can read it,
- the whole history in its checkout, because the baseline is a commit or a tag of it,
- nothing on `main`: the run writes to the wiki only, like the platform's run, so the ruleset of
  `main` needs no exception, and a row starts no build.

