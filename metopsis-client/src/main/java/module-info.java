/**
 * Java client of the Metopsis server: the REST API and the resumable event stream.
 *
 * <p>Uses {@code java.net.http} and Jackson 3 for the {@code com.metopsis.api} records. Every
 * call that waits on the network declares {@link InterruptedException}.
 */
module com.metopsis.client {
  requires transitive com.metopsis.api;
  requires transitive com.metopsis.core;
  requires transitive java.net.http;
  requires transitive tools.jackson.databind; // ApiJson.mapper() is part of the API

  exports com.metopsis.client;
}
