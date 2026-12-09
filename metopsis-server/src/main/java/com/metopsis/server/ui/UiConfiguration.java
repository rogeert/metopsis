package com.metopsis.server.ui;

import java.time.Duration;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the single-page UI that {@code metopsis-ui} builds into {@code classpath:/static}.
 *
 * <ul>
 *   <li>The UI's routes are forwarded to {@code index.html}, so a reload or a shared link to
 *       {@code /jobs/<id>} works; the router in the page takes it from there.
 *   <li>{@code index.html} is revalidated on every load (a deploy is picked up at once), while
 *       {@code /assets/**} have content hashes in their names and are cached for a year.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
public class UiConfiguration implements WebMvcConfigurer {

  /** Client-side routes; kept in sync with {@code src/main/ui/src/App.tsx}. */
  public static final List<String> ROUTES = List.of("/", "/jobs", "/jobs/{id}", "/submit", "/sources", "/pools", "/playback", "/callback");

  public UiConfiguration() {}

  @Override
  public void addViewControllers(ViewControllerRegistry registry) {
    ROUTES.forEach(route -> registry.addViewController(route).setViewName("forward:/index.html"));
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry.addResourceHandler("/index.html").addResourceLocations("classpath:/static/").setCacheControl(CacheControl.noCache());
    registry.addResourceHandler("/assets/**")
        .addResourceLocations("classpath:/static/assets/")
        .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
  }
}
