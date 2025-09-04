package com.metopsis.properties.config.factory;

import com.metopsis.properties.config.ConfigurationBinder;
import com.metopsis.properties.config.annotation.Configurable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.util.function.Supplier;

/**
 * Factory for creating and configuring objects without AspectJ weaving.
 * This replaces the AspectJ-based automatic configuration injection.
 * 
 * Usage:
 * - Replace: new MyClass() 
 * - With: ConfigurableObjectFactory.create(MyClass.class)
 */
public class ConfigurableObjectFactory {
    private static final Logger log = LoggerFactory.getLogger(ConfigurableObjectFactory.class);
    private static final ConfigurationBinder BINDER = new ConfigurationBinder();

    /**
     * Creates and configures an instance using the default constructor.
     */
    public static <T> T create(Class<T> clazz) {
        if (!clazz.isAnnotationPresent(Configurable.class)) {
            log.warn("Class {} is not annotated with @Configurable. Creating without binding.", 
                     clazz.getSimpleName());
            return createInstance(clazz);
        }
        
        T instance = createInstance(clazz);
        BINDER.bind(instance);
        log.debug("Created and configured instance of {}", clazz.getSimpleName());
        return instance;
    }

    /**
     * Creates and configures an instance using a custom supplier.
     */
    public static <T> T create(Class<T> clazz, Supplier<T> instanceSupplier) {
        T instance = instanceSupplier.get();
        if (clazz.isAnnotationPresent(Configurable.class)) {
            BINDER.bind(instance);
            log.debug("Configured existing instance of {}", clazz.getSimpleName());
        }
        return instance;
    }

    /**
     * Configures an already existing instance.
     */
    public static <T> T configure(T instance) {
        if (instance == null) {
            return null;
        }
        
        if (instance.getClass().isAnnotationPresent(Configurable.class)) {
            BINDER.bind(instance);
            log.debug("Configured existing instance of {}", instance.getClass().getSimpleName());
        }
        return instance;
    }

    private static <T> T createInstance(Class<T> clazz) {
        try {
            Constructor<T> constructor = clazz.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create instance of " + clazz.getName(), e);
        }
    }
}