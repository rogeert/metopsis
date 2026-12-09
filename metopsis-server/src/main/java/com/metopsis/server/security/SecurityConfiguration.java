package com.metopsis.server.security;

import com.metopsis.server.MetopsisServerProperties;
import com.metopsis.server.ui.UiConfiguration;
import jakarta.servlet.DispatcherType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Authentication is off by default. The {@code oidc} profile makes the server an OAuth2 resource
 * server: bearer JWTs from the configured issuer, roles from {@code
 * metopsis.server.security.roles-claim}.
 *
 * <ul>
 *   <li>{@code viewer}: GET on the API, the event stream and the OpenAPI document; playback links
 *       and the playback self-check;
 *   <li>{@code operator}: everything (submit, cancel, retry, actuator);
 *   <li>{@code /actuator/health} stays public (probes); details only for operators;
 *   <li>the UI's page, assets and {@code /api/ui-config} are public: they hold no data, and the
 *       page needs them to log in.
 * </ul>
 *
 * CSRF protection is disabled in both modes: the API takes no cookies, so there is no ambient
 * credential to forge.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

  static final String VIEWER = "viewer";
  static final String OPERATOR = "operator";

  public SecurityConfiguration() {}

  @Bean
  @Profile("!oidc")
  public SecurityFilterChain openAccess(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(a -> a.anyRequest().permitAll())
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .build();
  }

  @Bean
  @Profile("oidc")
  public SecurityFilterChain oidc(HttpSecurity http, MetopsisServerProperties properties) throws Exception {
    return http.authorizeHttpRequests(a -> a
            // error dispatches render the original status; the original request was already authorized
            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
            .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
            // the UI's page and assets hold no data; the page logs in itself, using ui-config
            .requestMatchers(HttpMethod.GET, uiPaths()).permitAll()
            .requestMatchers(HttpMethod.GET, "/api/**", "/v3/api-docs/**").hasAnyRole(VIEWER, OPERATOR)
            // POSTs that only read: where a title would go, what a folder holds
            .requestMatchers(HttpMethod.POST, "/api/library:place", "/api/library:inspect").hasAnyRole(VIEWER, OPERATOR)
            // watching: a link to a package, and the read-only check of nginx's protection
            .requestMatchers(HttpMethod.POST, "/api/playback/links", "/api/playback/checks").hasAnyRole(VIEWER, OPERATOR)
            .anyRequest().hasRole(OPERATOR))
        .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(new JwtRolesConverter(properties.security().rolesClaim()))))
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .build();
  }

  private static String[] uiPaths() {
    List<String> paths = new ArrayList<>(UiConfiguration.ROUTES);
    paths.addAll(List.of("/index.html", "/assets/**", "/favicon.svg", "/api/ui-config"));
    return paths.toArray(String[]::new);
  }
}
