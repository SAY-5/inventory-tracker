package com.say5.inventory.cloudwatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record AlertSpec(
        @JsonProperty("name") String name,
        @JsonProperty("metric") String metric,
        @JsonProperty("namespace") String namespace,
        @JsonProperty("statistic") String statistic,
        @JsonProperty("dimensions") List<Dimension> dimensions,
        @JsonProperty("threshold") double threshold,
        @JsonProperty("comparison") String comparison,
        @JsonProperty("evaluation-periods") int evaluationPeriods,
        @JsonProperty("period-seconds") int periodSeconds,
        @JsonProperty("actions") List<Action> actions) {

    public record Dimension(@JsonProperty("name") String name, @JsonProperty("value") String value) {}

    public record Action(@JsonProperty("publish-to-topic") String publishToTopic) {}
}
