/**
 * The REST contract of the Metopsis server: plain records serialized as JSON.
 *
 * <p>Deliberately free of dependencies (no Jackson or Spring annotations), so a client can use any
 * JSON library. Fields that can be absent are {@code null} on the wire, which maps directly to
 * OpenAPI and TypeScript nullable types; each record documents when.
 */
module com.metopsis.api {
  exports com.metopsis.api;
}
