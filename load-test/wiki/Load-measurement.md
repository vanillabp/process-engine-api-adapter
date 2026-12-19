# Load measurement

Once a week, the Process-Engine-API adapter runs a fixed amount of work against the in-memory mock
of the Process-Engine-API: once with the adapter of the current commit and once with a baseline. The
baseline is a pinned commit until the first release, and the newest release after that. The graph
below shows the ratio between the two: the median of the current commit's rounds divided by the
median of the baseline's rounds. A line at 1.0 means the current commit costs what the baseline
cost, on the same machine and in the same hour. The band shows the fastest and the slowest round of
the current commit. The dashed line is the threshold: a time which stays above it in two weeks in a
row opens an issue. A changed count of database statements opens one at once.

The graph shows factors and nothing else. It does not say how fast your application will be. The
handlers of the run do nothing, the mock answers at once, and the outbox runs on an in-memory
database. Do not compare it with the graphs of the platform or of another adapter: they run on
another BPMS, and two BPMS are not comparable.

## Spring Boot

![Spring Boot](load/spring-boot.svg)

## The numbers

[One file](load/spring-boot.csv) holds every week, one row each. A row names the commit, the
baseline it was compared with, the runner and its cores, the Process-Engine-API of both sides and
the database. For every number it holds the median of both sides, the ratio, and the smallest and
largest round of the current commit. A new Process-Engine-API version is a step in the graph, and
only the row tells it apart from a change of the adapter. The weekly run writes the file. Do not
edit a row by hand. A new row is compared with the row before it.

[`load-test/README.md`](https://github.com/vanillabp/process-engine-api-adapter/blob/main/load-test/README.md)
says what each number means, how to run the same work on your own machine, and what to look at when
the run turns red.
