package io.vanillabp.pea.loadtest;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import dev.bpmcrafters.processengineapi.Empty;
import dev.bpmcrafters.processengineapi.ExecutionMode;
import dev.bpmcrafters.processengineapi.correlation.CorrelateMessageCmd;
import dev.bpmcrafters.processengineapi.process.ProcessInformation;
import dev.bpmcrafters.processengineapi.process.StartProcessCommand;
import dev.bpmcrafters.processengineapi.task.CompleteTaskByErrorCmd;
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd;
import dev.bpmcrafters.processengineapi.task.FailTaskCmd;
import io.vanillabp.pea.mock.InMemoryProcessEngine;

/**
 * The in-memory mock of this repository, which tells the driver what the adapter asked of it.
 * It is the same mock the integration tests use. The application defines it as a bean, so
 * the adapter's default mock backs off and the adapter talks to this one.
 * <p>
 * A real engine runs the model by itself: after a start or a completion it delivers the next
 * task, and after the last element the instance ends. The mock runs no model, and a test
 * delivers every task by hand. So this class reports each start, completion and correlation
 * which reached the engine in phase two, and {@link MockLoadDriver} answers like an engine.
 * That is the same loop the driver of the platform closes around its BPMS double.
 * <p>
 * The mock also keeps things which a real engine does not keep, so the round does not
 * measure them growing:
 * <ul>
 * <li>It records every call for tests to assert, in a list which copies itself on every
 * call. This class forgets the recorded calls at once.</li>
 * <li>It keeps every started instance. This class ends the instance once its message was
 * correlated, as an engine ends it after the last element.</li>
 * </ul>
 * The rest of what it keeps, such as the completed tasks, the driver clears after each work,
 * see {@link MockLoadDriver}.
 */
public class ReportingProcessEngine extends InMemoryProcessEngine {

  /**
   * The name of the variable which carries the id of the workflow aggregate. The adapter
   * names it after the id property of the aggregate, and LoadAggregates of the harness says
   * that this is <code>id</code>.
   */
  static final String AGGREGATE_ID_VARIABLE = "id";

  /**
   * What the driver hears about the calls which reached the engine.
   */
  interface Listener {

    /**
     * A workflow was started in phase two, and the engine created its instance.
     *
     * @param aggregateId The id of the workflow aggregate
     * @param instanceId The id of the instance the engine answered with
     */
    void started(
        String aggregateId,
        String instanceId);

    /**
     * A task was completed in phase two.
     *
     * @param taskId The id of the task
     */
    void completed(
        String taskId);

    /**
     * A message was correlated in phase two.
     *
     * @param aggregateId The correlation key, which is the id of the workflow aggregate
     */
    void correlated(
        String aggregateId);

    /**
     * A task was failed or completed by a BPMN error. Neither happens in the load process, so
     * the workflow failed.
     *
     * @param taskId The id of the task
     * @param reason What the adapter reported
     */
    void failed(
        String taskId,
        String reason);

  }

  private static final Listener NOBODY = new Listener() {

    @Override
    public void started(
        final String aggregateId,
        final String instanceId) {
    }

    @Override
    public void completed(
        final String taskId) {
    }

    @Override
    public void correlated(
        final String aggregateId) {
    }

    @Override
    public void failed(
        final String taskId,
        final String reason) {
    }

  };

  private volatile Listener listener = NOBODY;

  /**
   * An engine which reports to nobody yet, see {@link #reportTo(Listener)}.
   */
  public ReportingProcessEngine() {

    super();

  }

  /**
   * Says who hears about the calls from now on.
   *
   * @param listener The driver
   */
  void reportTo(
      final Listener listener) {

    this.listener = listener;

  }

  @Override
  public CompletableFuture<ProcessInformation> startProcess(
      final StartProcessCommand cmd) {

    final var answer = super.startProcess(cmd);
    invocations.clear();
    if ((cmd.executionMode() != ExecutionMode.SYNC) || answer.isCompletedExceptionally()) {
      return answer;
    }
    final Map<String, ?> payload = cmd.get();
    final var aggregateId = payload == null
        ? null
        : payload.get(AGGREGATE_ID_VARIABLE);
    if (aggregateId != null) {
      listener.started(String.valueOf(aggregateId), answer.join().getInstanceId());
    }
    return answer;

  }

  @Override
  public CompletableFuture<Empty> completeTask(
      final CompleteTaskCmd cmd) {

    final var answer = super.completeTask(cmd);
    invocations.clear();
    // a preflight only checks, and the task stays where it is
    if ((cmd.executionMode() != ExecutionMode.PREFLIGHT_CHECK) && !answer.isCompletedExceptionally()) {
      listener.completed(cmd.getTaskId());
    }
    return answer;

  }

  @Override
  public CompletableFuture<Empty> correlateMessage(
      final CorrelateMessageCmd cmd) {

    final var answer = super.correlateMessage(cmd);
    invocations.clear();
    final var correlation = cmd.getCorrelation() == null
        ? null
        : cmd.getCorrelation().get();
    if ((correlation == null) || answer.isCompletedExceptionally()) {
      return answer;
    }
    final var aggregateId = correlation.getCorrelationKey();
    // the message is the last element before the end, so the instance ends here
    getStartedInstances()
        .removeIf(instance -> aggregateId.equals(String.valueOf(instance.variables().get(AGGREGATE_ID_VARIABLE))));
    listener.correlated(aggregateId);
    return answer;

  }

  @Override
  public CompletableFuture<Empty> completeTaskByError(
      final CompleteTaskByErrorCmd cmd) {

    final var answer = super.completeTaskByError(cmd);
    invocations.clear();
    if (cmd.executionMode() != ExecutionMode.PREFLIGHT_CHECK) {
      listener.failed(cmd.getTaskId(), "BPMN error '%s'".formatted(cmd.getErrorCode()));
    }
    return answer;

  }

  @Override
  public CompletableFuture<Empty> failTask(
      final FailTaskCmd cmd) {

    final var answer = super.failTask(cmd);
    invocations.clear();
    listener.failed(cmd.getTaskId(), "failed: %s".formatted(cmd.getReason()));
    return answer;

  }

}
