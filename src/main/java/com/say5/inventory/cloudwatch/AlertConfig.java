package com.say5.inventory.cloudwatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record AlertConfig(@JsonProperty("alerts") List<AlertSpec> alerts) {}
