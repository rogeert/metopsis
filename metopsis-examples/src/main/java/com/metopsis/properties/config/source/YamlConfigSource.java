package com.metopsis.properties.config.source;

import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class YamlConfigSource {
    public Map<String, String> load(InputStream inputStream) {
        Yaml yaml = new Yaml();
        Map<String, Object> yamlMap = yaml.load(inputStream);
        return flattenMap(yamlMap);
    }

    private Map<String, String> flattenMap(Map<String, Object> source) {
        Map<String, String> flatMap = new LinkedHashMap<>();
        if (source == null) {
            return flatMap;
        }
        flattenRecursively("", source, flatMap);
        return flatMap;
    }

    private void flattenRecursively(
            String prefix,
            Map<String, Object> source,
            Map<String, String> target
    ) {
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            String newPrefix = prefix.isEmpty()
                    ? entry.getKey()
                    : prefix + "." + entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map) {
                flattenRecursively(
                        newPrefix,
                        (Map<String, Object>) value,
                        target
                );
            } else if (value instanceof List) {
                target.put(newPrefix, value.toString());
            } else if (value != null) {
                target.put(newPrefix, value.toString());
            }
        }
    }
}