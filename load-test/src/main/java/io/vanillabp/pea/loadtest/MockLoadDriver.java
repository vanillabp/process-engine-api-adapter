package io.vanillabp.pea.loadtest;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.bpmcrafters.processengineapi.CommonRestrictions;
import io.vanillabp.loadharness.FixedWork;
import io.vanillabp.loadharness.LoadAggregate;
import io.vanillabp.loadharness.LoadAggregates;
import io.vanillabp.loadharness.LoadApplication;
import io.vanillabp.loadharness.LoadDriver;
import io.vanillabp.loadharness.LoadProcess;
import io.vanillabp.loadharness.StatementCounter;

/**
 * Runs the fixed work of the platform's load run against the in-memory mock of the
 * Process-Engine-API.
 * <p>
 * The driver of the platform plays the BPMS: it hears every phase-two call of the double and
 * hands in the next step itself. This driver does the same around the mock of this
 * repository, because the mock runs no model either. {@link ReportingProcessEngine} tells it
 * which start, completion and correlation reached the engine, and the driver answers as an
 * engine would: it delivers the next task through the subscription the adapter opened. The
 * driver also does what the application does: it starts the workflows, completes the task
 * which the application completes later, and correlates the message.
 * <p>
 * A workflow is done when its correlation reached the engine, as in the platform's run. This
 * adapter has no <code>&#64;WorkflowEnded</code>: the Process-Engine-API does not tell a
 * subscriber that an instance ended.
 * <p>
 * It keeps the rest of the shape of the platform's driver. The work runs on the same number
 * of slots, with the same number of workflows per slot at the same time, and it counts the
 * statements of the same operations in the same way. The mock hands a delivered task to the
 * adapter on the thread which delivers it, and the adapter completes a service task on that
 * thread too. So the statements of a service task are counted, like on the platform.
 * <p>
 * Each delivery names the BPMN element and the instance, as a real engine does. Without the
 * instance, the mock would look for it among every instance it ever started.
 * <p>
 * The phase-two delay of the work is not used. The mock answers at once.
 */
public class MockLoadDriver extends LoadDriver implements ReportingProcessEngine.Listener {

  private static final Logger log = LoggerFactory.getLogger(MockLoadDriver.class);

  private final LoadAggregates aggregates;

  private final ReportingProcessEngine engine;

  private final AtomicInteger runs = new AtomicInteger();

  private volatile Run current;

  /**
   * A driver for the aggregates of the given store, around the given engine.
   *
   * @param aggregates Where the aggregates of the load process live. The driver forgets the
   *          aggregate of a workflow which ended
   * @param engine The mock the adapter talks to. The driver registers itself there
   */
  public MockLoadDriver(
      final LoadAggregates aggregates,
      final ReportingProcessEngine engine) {

    super(aggregates);
    this.aggregates = aggregates;
    this.engine = engine;
    engine.reportTo(this);

  }

  @Override
  public WorkResult run(
      final LoadApplication application,
      final FixedWork work,
      final Duration timeout) {

    final var run = new Run(runs.incrementAndGet(), application, work);
    current = run;
    final var started = System.nanoTime();
    final var deadline = started + timeout.toNanos();
    try {
      for (var index = 0; index < work.workflows(); index++) {
        if (!run.inFlight.tryAcquire(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
          break;
        }
        final var aggregateId = "run%d-workflow%d".formatted(run.number, index);
        run.submit(aggregateId, () -> run.start(aggregateId));
      }
      final var finished = run.done.await(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
      final var wallTime = Duration.ofNanos(System.nanoTime() - started);
      if (!finished) {
        log
            .warn(
                "The load run gave up after {}: {} of {} workflows did not finish",
                timeout,
                run.done.getCount(),
                work.workflows());
      }
      return new WorkResult(
          work, wallTime, Map
              .of(
                  Operation.START, List.copyOf(run.statements.get(Operation.START)),
                  Operation.TASK, List.copyOf(run.statements.get(Operation.TASK)),
                  Operation.COMPLETION, List.copyOf(run.statements.get(Operation.COMPLETION)),
                  Operation.CORRELATION, List.copyOf(
                      run.statements.get(Operation.CORRELATION))), run.failures.get() + (int) run.done.getCount());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("The load run was interrupted", e);
    } finally {
      run.slots.shutdownNow();
      current = null;
      // The mock keeps the completed tasks and their payloads for tests to assert. A real
      // engine keeps nothing of the kind, and the round reads the live set right after this
      // work. Every workflow of the work has ended or failed, so nothing here is needed.
      engine.clearTaskRecordings();
    }

  }

  /**
   * The task which the application completes later was delivered, and its id is saved.
   *
   * @param aggregateId The id of the workflow aggregate
   */
  void waitTaskDelivered(
      final String aggregateId) {

    final var run = runOf(aggregateId);
    if (run == null) {
      return;
    }
    run.submit(aggregateId, () -> run.complete(aggregateId));

  }

  @Override
  public void started(
      final String aggregateId,
      final String instanceId) {

    final var run = runOf(aggregateId);
    if (run == null) {
      return;
    }
    run.instances.put(aggregateId, instanceId);
    run.submit(aggregateId, () -> run.deliverStep(aggregateId, 0));

  }

  @Override
  public void completed(
      final String taskId) {

    final var separator = taskId.lastIndexOf('/');
    if (separator < 0) {
      return;
    }
    final var aggregateId = taskId.substring(0, separator);
    final var run = runOf(aggregateId);
    if (run == null) {
      return;
    }
    final var elementId = taskId.substring(separator + 1);
    if (LoadProcess.WAIT_ELEMENT.equals(elementId)) {
      run.submit(aggregateId, () -> run.correlate(aggregateId));
      return;
    }
    final var next = run.stepAfter(elementId);
    if (next < run.work.serviceTasks()) {
      run.submit(aggregateId, () -> run.deliverStep(aggregateId, next));
    } else {
      run.submit(aggregateId, () -> run.deliverWait(aggregateId));
    }

  }

  @Override
  public void correlated(
      final String aggregateId) {

    final var run = runOf(aggregateId);
    if (run == null) {
      return;
    }
    run.finish(aggregateId);

  }

  @Override
  public void failed(
      final String taskId,
      final String reason) {

    final var separator = taskId.lastIndexOf('/');
    if (separator < 0) {
      return;
    }
    final var aggregateId = taskId.substring(0, separator);
    final var run = runOf(aggregateId);
    if (run == null) {
      return;
    }
    run.fail(aggregateId, new IllegalStateException("Task '%s' %s".formatted(taskId, reason)));

  }

  /**
   * The run which a workflow belongs to. A workflow of an earlier run, or a second report of
   * a workflow which ended, belongs to none and is ignored. Ignoring it means that no
   * workflow is counted twice.
   */
  private Run runOf(
      final String aggregateId) {

    final var run = current;
    if ((run == null) || !run.running.containsKey(aggregateId)) {
      return null;
    }
    return run;

  }

  private final class Run {

    private final int number;

    private final LoadApplication application;

    private final FixedWork work;

    private final ThreadPoolExecutor slots;

    private final CountDownLatch done;

    private final Map<String, Boolean> running = new ConcurrentHashMap<>();

    /**
     * The instance the engine created for each running workflow, keyed by the aggregate id.
     */
    private final Map<String, String> instances = new ConcurrentHashMap<>();

    private final Map<Operation, Queue<Long>> statements = new ConcurrentHashMap<>();

    private final AtomicInteger failures = new AtomicInteger();

    private final Semaphore inFlight;

    private Run(
        final int number,
        final LoadApplication application,
        final FixedWork work) {

      this.number = number;
      this.application = application;
      this.work = work;
      this.done = new CountDownLatch(work.workflows());
      this.inFlight = new Semaphore(work.slots() * WORKFLOWS_PER_SLOT);
      for (final var operation : Operation.values()) {
        statements.put(operation, new ConcurrentLinkedQueue<>());
      }
      final var threads = new AtomicInteger();
      this.slots = new ThreadPoolExecutor(
          work.slots(), work.slots(), 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), runnable -> {
            final var thread = new Thread(runnable, "load-slot-%d-%d".formatted(number, threads.incrementAndGet()));
            thread.setDaemon(true);
            return thread;
          });

    }

    private void submit(
        final String aggregateId,
        final Runnable action) {

      slots.execute(() -> {
        try {
          action.run();
        } catch (RuntimeException e) {
          fail(aggregateId, e);
        }
      });

    }

    private void start(
        final String aggregateId) {

      running.put(aggregateId, Boolean.TRUE);
      final var counted = StatementCounter
          .count(() -> application
              .inTransaction(() -> application.processService().startWorkflow(new LoadAggregate(aggregateId))));
      statements.get(Operation.START).add(counted.statements());

    }

    /**
     * The position of the service task after the given element.
     */
    private int stepAfter(
        final String elementId) {

      for (var index = 0; index < work.serviceTasks(); index++) {
        if (LoadProcess.stepElement(index).equals(elementId)) {
          return index + 1;
        }
      }
      throw new IllegalStateException("'%s' is no element of the load process".formatted(elementId));

    }

    /**
     * Delivers a service task. The adapter runs its method and completes it on this thread,
     * so the count holds the whole task, as on the platform. The completion reaches
     * {@link #completed(String)}, which hands in the next step.
     */
    private void deliverStep(
        final String aggregateId,
        final int index) {

      final var counted = StatementCounter.count(() -> {
        deliver(aggregateId, LoadProcess.stepElement(index), LoadProcess.STEP);
        return null;
      });
      statements.get(Operation.TASK).add(counted.statements());

    }

    /**
     * Delivers the task which the application completes later. Its method keeps the task
     * open and tells the driver after the commit, see {@link LoadWorkflowService}.
     */
    private void deliverWait(
        final String aggregateId) {

      deliver(aggregateId, LoadProcess.WAIT_ELEMENT, LoadProcess.WAIT);

    }

    private void deliver(
        final String aggregateId,
        final String elementId,
        final String taskDefinition) {

      final var instanceId = instances.get(aggregateId);
      engine
          .deliverTask(
              "%s/%s".formatted(aggregateId, elementId), taskDefinition, LoadProcess.BPMN_PROCESS_ID, Map
                  .of(ReportingProcessEngine.AGGREGATE_ID_VARIABLE, aggregateId), Map
                      .of(
                          CommonRestrictions.ACTIVITY_ID, elementId,
                          CommonRestrictions.PROCESS_INSTANCE_ID, instanceId));

    }

    /**
     * The task which the application completes later was delivered, and its id is saved.
     */
    private void complete(
        final String aggregateId) {

      final var counted = StatementCounter.count(() -> application.inTransaction(() -> {
        final var aggregate = aggregates.loadById(aggregateId);
        return application.processService().completeTask(aggregate, aggregate.getWaitTaskId());
      }));
      statements.get(Operation.COMPLETION).add(counted.statements());

    }

    private void correlate(
        final String aggregateId) {

      final var counted = StatementCounter.count(() -> application.inTransaction(() -> application
          .processService()
          .correlateMessage(aggregates.loadById(aggregateId), LoadProcess.MESSAGE)));
      statements.get(Operation.CORRELATION).add(counted.statements());

    }

    private void finish(
        final String aggregateId) {

      if (running.remove(aggregateId) != null) {
        instances.remove(aggregateId);
        aggregates.forget(aggregateId);
        done.countDown();
        inFlight.release();
      }

    }

    private void fail(
        final String aggregateId,
        final Throwable failure) {

      log.warn("The load work of workflow '{}' failed", aggregateId, failure);
      failures.incrementAndGet();
      if (running.remove(aggregateId) != null) {
        instances.remove(aggregateId);
        done.countDown();
        inFlight.release();
      }

    }

  }

}
