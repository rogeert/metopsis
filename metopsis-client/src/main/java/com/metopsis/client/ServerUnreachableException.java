package com.metopsis.client;

import com.metopsis.core.MetopsisException;
import java.net.URI;

/** No usable answer from the server: connection refused, timeout, TLS, an unexpected payload. */
public class ServerUnreachableException extends MetopsisException {

  public ServerUnreachableException(URI server, String reason, Throwable cause) {
    super("Cannot reach the Metopsis server at " + server + ": " + reason, cause);
  }
}
