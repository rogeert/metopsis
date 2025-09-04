package com.metopsis.api.job.statemachine;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.function.Consumer;

@RequiredArgsConstructor
@Getter
public abstract class Transition<T, S, E> {

  @NotNull
  private final S source;

  @NotNull
  private final E event;

  @NotNull
  private final S destination;

  @NotNull
  private final List<Consumer<T>> preTransactionActions;

  @NotNull
  private final List<Consumer<T>> postTransactionActions;

}
