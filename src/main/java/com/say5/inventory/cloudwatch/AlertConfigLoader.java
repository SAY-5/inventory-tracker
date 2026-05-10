package com.say5.inventory.cloudwatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.core.io.Resource;

public class AlertConfigLoader {

    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory());

    public AlertConfig load(Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            AlertConfig cfg = yaml.readValue(in, AlertConfig.class);
            if (cfg == null || cfg.alerts() == null) {
                return new AlertConfig(List.of());
            }
            return cfg;
        } catch (IOException e) {
            throw new IllegalStateException("failed to load alert config from " + resource, e);
        }
    }

    public AlertConfig parse(String yamlText) {
        try {
            AlertConfig cfg = yaml.readValue(yamlText, AlertConfig.class);
            if (cfg == null || cfg.alerts() == null) {
                return new AlertConfig(List.of());
            }
            return cfg;
        } catch (IOException e) {
            throw new IllegalArgumentException("invalid alert YAML", e);
        }
    }
}
