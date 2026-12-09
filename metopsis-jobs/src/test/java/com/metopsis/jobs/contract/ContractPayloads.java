package com.metopsis.jobs.contract;

import com.metopsis.jobs.task.TaskPayload;

/** Payloads for store contract tests; persistent stores register them with their codec. */
public final class ContractPayloads {

  private ContractPayloads() {
    // namespace
  }

  /** A payload with no behaviour: contract tests never run it. */
  public record Noop(String name) implements TaskPayload {
    @Override
    public String type() {
      return "contract-noop";
    }
  }
}
