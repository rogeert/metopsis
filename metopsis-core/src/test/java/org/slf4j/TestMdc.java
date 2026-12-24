package org.slf4j;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.helpers.BasicMDCAdapter;
import org.slf4j.spi.MDCAdapter;

/** The logger of the tests has no MDC. In this package, because SLF4J lets nobody else exchange it. */
public final class TestMdc implements AutoCloseable {

    private final MDCAdapter before = MDC.getMDCAdapter();

    private TestMdc(MDCAdapter adapter) {
        MDC.setMDCAdapter(adapter);
    }

    /** New threads start without values, as with Logback. */
    public static TestMdc perThread() {
        return new TestMdc(new PerThread());
    }

    /** New threads inherit the values, as with java.util.logging. */
    public static TestMdc inherited() {
        return new TestMdc(new BasicMDCAdapter());
    }

    public static TestMdc broken() {
        return new TestMdc((MDCAdapter) Proxy.newProxyInstance(
                TestMdc.class.getClassLoader(), new Class<?>[] {MDCAdapter.class}, (proxy, method, arguments) -> {
                    throw new IllegalStateException("The MDC is broken.");
                }));
    }

    @Override
    public void close() {
        MDC.setMDCAdapter(before);
    }

    private static final class PerThread extends BasicMDCAdapter {

        private final ThreadLocal<Map<String, String>> values = ThreadLocal.withInitial(HashMap::new);

        @Override
        public void put(String key, String value) {
            values.get().put(key, value);
        }

        @Override
        public String get(String key) {
            return values.get().get(key);
        }

        @Override
        public void clear() {
            values.remove();
        }

        @Override
        public Map<String, String> getCopyOfContextMap() {
            return values.get().isEmpty() ? null : new HashMap<>(values.get());
        }

        @Override
        public void setContextMap(Map<String, String> copy) {
            values.set(new HashMap<>(copy));
        }
    }
}
