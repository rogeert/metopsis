package com.metopsis.api.job.statemachine;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Getter
@EqualsAndHashCode
public abstract class TransitionKey<S, E> {
    
    private final S source;
    
    private final E event;
}
