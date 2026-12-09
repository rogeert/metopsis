package com.metopsis.client;

import com.metopsis.api.CancellationView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.LogLineView;
import com.metopsis.api.PoolView;
import com.metopsis.api.ProblemView;
import com.metopsis.api.SubmissionView;
import com.metopsis.api.ValidationView;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Client of a Metopsis server.
 *
 * <p>Thread-safe; share one per server. Errors are {@link ApiException} (the server said no) or
 * {@link ServerUnreachableException} (no usable answer). Every call blocks the calling thread
 * (virtual threads welcome) and is interruptible.
 */
public final class MetopsisClient implements AutoCloseable {

  private static final String YAML = "application/yaml";
  private static final TypeReference<List<JobView>> JOBS = new TypeReference<>() {};
  private static final TypeReference<List<LogLineView>> LOG = new TypeReference<>() {};
  private static final TypeReference<List<PoolView>> POOLS = new TypeReference<>() {};
  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  private final URI server;
  private final String token;
  private final Duration requestTimeout;
  private final Duration reconnectFor;
  private final HttpClient http;
  private final JsonMapper json = ApiJson.mapper();
  private final Set<EventStream> streams = ConcurrentHashMap.newKeySet();

  private MetopsisClient(Builder b) {
    this.server = b.server;
    this.token = b.token;
    this.requestTimeout = b.requestTimeout;
    this.reconnectFor = b.reconnectFor;
    // never follow redirects: the API does not use them, and following one could carry the
    // bearer token to another host
    this.http = HttpClient.newBuilder().connectTimeout(b.connectTimeout).followRedirects(HttpClient.Redirect.NEVER).build();
  }

  /**
   * @param server the base URL, e.g. {@code http://localhost:8080}; a path is kept (reverse
   *     proxies), the API lives under {@code <server>/api}
   */
  public static Builder builder(URI server) {
    return new Builder(server);
  }

  public URI server() {
    return server;
  }

  public List<JobView> jobs(JobFilter filter) throws InterruptedException {
    List<String> query = new ArrayList<>();
    filter.statuses().stream().sorted().forEach(s -> query.add("status=" + s.name()));
    if (filter.group() != null) {
      query.add("group=" + encode(filter.group()));
    }
    filter.labels().forEach((k, v) -> query.add("label=" + encode(k + "=" + v)));
    query.add("limit=" + filter.limit());
    if (filter.before() != null) {
      query.add("before=" + encode(filter.before()));
    }
    return read(send(get("/api/jobs?" + String.join("&", query))), JOBS);
  }

  /** Empty if the server has no such job. */
  public Optional<JobView> job(String id) throws InterruptedException {
    try {
      return Optional.of(read(send(get("/api/jobs/" + segment(id))), JobView.class));
    } catch (ApiException e) {
      if (e.status() == 404) {
        return Optional.empty();
      }
      throw e;
    }
  }

  /**
   * @param jobFile a job file, YAML or JSON
   * @param variables set or override variables of the job file; the server's environment is not
   *     readable from job files submitted over HTTP
   */
  public SubmissionView submit(String jobFile, Map<String, String> variables) throws InterruptedException {
    return read(send(postJobFile("/api/jobs", jobFile, variables)), SubmissionView.class);
  }

  /** What {@link #submit} would create, without submitting anything. */
  public ValidationView validate(String jobFile, Map<String, String> variables) throws InterruptedException {
    return read(send(postJobFile("/api/jobs:validate", jobFile, variables)), ValidationView.class);
  }

  /** A running job stops shortly after ({@code cancelRequested}); 409 if already finished. */
  public JobView cancel(String id) throws InterruptedException {
    return read(send(post("/api/jobs/" + segment(id) + "/cancel")), JobView.class);
  }

  /** Submits a copy of a finished job (same spec and group) and returns the copy. */
  public JobView retry(String id) throws InterruptedException {
    return read(send(post("/api/jobs/" + segment(id) + "/retry")), JobView.class);
  }

  /** @return how many jobs were cancelled */
  public int cancelGroup(String group) throws InterruptedException {
    return read(send(post("/api/groups/" + segment(group) + "/cancel")), CancellationView.class).cancelled();
  }

  /** Log lines with a sequence greater than {@code after} (0 for all), oldest first. */
  public List<LogLineView> log(String id, long after) throws InterruptedException {
    return read(send(get("/api/jobs/" + segment(id) + "/log?after=" + after)), LOG);
  }

  public List<PoolView> pools() throws InterruptedException {
    return read(send(get("/api/pools")), POOLS);
  }

  /**
   * Opens the job event stream. It reconnects by itself and resumes where it was; see {@link
   * EventStream}.
   *
   * @param lastEventId resume after this event (from an earlier stream), or empty for live events
   */
  public EventStream events(Optional<String> lastEventId) {
    EventStream stream = new EventStream(this, lastEventId, reconnectFor, EventStream.QUEUE);
    streams.add(stream);
    return stream;
  }

  void forget(EventStream stream) {
    streams.remove(stream);
  }

  // package-private: used by EventStream

  HttpRequest eventsRequest(Optional<String> lastEventId) {
    HttpRequest.Builder b = authorized(HttpRequest.newBuilder(uri("/api/events"))).header("Accept", "text/event-stream").GET();
    lastEventId.ifPresent(id -> b.header("Last-Event-ID", id));
    return b.build();
  }

  HttpClient http() {
    return http;
  }

  JsonMapper json() {
    return json;
  }

  ApiException problem(int status, String body) {
    try {
      Map<String, Object> problem = json.readValue(body, MAP);
      List<ProblemView> problems = problem.get("problems") instanceof List<?> list
          ? json.convertValue(list, new TypeReference<List<ProblemView>>() {})
          : List.of();
      return new ApiException(status, (String) problem.get("title"), (String) problem.get("detail"), problems);
    } catch (JacksonException | ClassCastException notAProblem) {
      // e.g. a proxy's HTML error page
      return new ApiException(status, null, "HTTP " + status + " from " + server, List.of());
    }
  }

  private HttpRequest get(String path) {
    return authorized(HttpRequest.newBuilder(uri(path))).timeout(requestTimeout).header("Accept", "application/json").GET().build();
  }

  private HttpRequest post(String path) {
    return authorized(HttpRequest.newBuilder(uri(path)))
        .timeout(requestTimeout)
        .header("Accept", "application/json")
        .POST(HttpRequest.BodyPublishers.noBody())
        .build();
  }

  private HttpRequest postJobFile(String path, String jobFile, Map<String, String> variables) {
    List<String> query = variables.entrySet().stream().map(e -> "var=" + encode(e.getKey() + "=" + e.getValue())).toList();
    String target = query.isEmpty() ? path : path + "?" + String.join("&", query);
    return authorized(HttpRequest.newBuilder(uri(target)))
        .timeout(requestTimeout)
        .header("Accept", "application/json")
        // YAML is a superset of JSON: one content type covers both
        .header("Content-Type", YAML)
        .POST(HttpRequest.BodyPublishers.ofString(jobFile, StandardCharsets.UTF_8))
        .build();
  }

  private HttpRequest.Builder authorized(HttpRequest.Builder b) {
    if (token != null) {
      b.header("Authorization", "Bearer " + token);
    }
    return b;
  }

  private URI uri(String pathAndQuery) {
    String base = server.toString();
    return URI.create((base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + pathAndQuery);
  }

  private String send(HttpRequest request) throws InterruptedException {
    HttpResponse<String> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new ServerUnreachableException(server, Objects.requireNonNullElse(e.getMessage(), e.getClass().getSimpleName()), e);
    }
    if (response.statusCode() >= 300 && response.statusCode() < 400) {
      throw new ServerUnreachableException(server, "redirected to " + response.headers().firstValue("Location").orElse("?")
          + "; use that address as the server URL", null);
    }
    if (response.statusCode() >= 400) {
      throw problem(response.statusCode(), response.body());
    }
    return response.body();
  }

  private <T> T read(String body, Class<T> type) {
    try {
      return json.readValue(body, type);
    } catch (JacksonException e) {
      throw new ServerUnreachableException(server, "unexpected response (" + e.getOriginalMessage() + ")", e);
    }
  }

  private <T> T read(String body, TypeReference<T> type) {
    try {
      return json.readValue(body, type);
    } catch (JacksonException e) {
      throw new ServerUnreachableException(server, "unexpected response (" + e.getOriginalMessage() + ")", e);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /** A path segment: URLEncoder targets forms, where a space is '+'. */
  private static String segment(String value) {
    return encode(value).replace("+", "%20");
  }

  /** Closes the open event streams first: the HTTP client waits for open exchanges to end. */
  @Override
  public void close() {
    List.copyOf(streams).forEach(EventStream::close);
    http.close();
  }

  /** Configures a {@link MetopsisClient}. */
  public static final class Builder {

    private final URI server;
    private String token;
    private Duration connectTimeout = Duration.ofSeconds(10);
    private Duration requestTimeout = Duration.ofSeconds(60);
    private Duration reconnectFor = Duration.ofSeconds(60);

    private Builder(URI server) {
      Objects.requireNonNull(server, "server");
      if (!"http".equals(server.getScheme()) && !"https".equals(server.getScheme())) {
        throw new IllegalArgumentException("The server URL must be http or https, got " + server);
      }
      this.server = server;
    }

    /** Sent as {@code Authorization: Bearer …} (servers running the {@code oidc} profile). */
    public Builder bearerToken(String token) {
      this.token = token == null || token.isBlank() ? null : token.strip();
      return this;
    }

    public Builder connectTimeout(Duration timeout) {
      this.connectTimeout = Objects.requireNonNull(timeout);
      return this;
    }

    /** For REST calls. Validating a job file probes its inputs, so allow for that. */
    public Builder requestTimeout(Duration timeout) {
      this.requestTimeout = Objects.requireNonNull(timeout);
      return this;
    }

    /**
     * How long an event stream keeps trying to reconnect before {@link EventStream#next} fails
     * with {@link ServerUnreachableException}.
     */
    public Builder reconnectFor(Duration duration) {
      this.reconnectFor = Objects.requireNonNull(duration);
      return this;
    }

    public MetopsisClient build() {
      return new MetopsisClient(this);
    }
  }
}
