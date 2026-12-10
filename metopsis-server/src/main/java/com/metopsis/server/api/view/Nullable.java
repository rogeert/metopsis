package com.metopsis.server.api.view;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * This record component can be {@code null} on the wire; every other one never is.
 *
 * <p>Declared here rather than taken from a library so this module stays dependency-free. The
 * server reads it to write the OpenAPI document: every component is {@code required} (always
 * present), and these are also nullable, so generated clients (the UI's TypeScript types) get
 * {@code T | null} exactly where it is true.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Nullable {}
