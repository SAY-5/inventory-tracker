package com.say5.inventory.sqs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RequestIdDeduperTest {

    @Test
    void firstSeen_returnsTrue_thenFalse() {
        RequestIdDeduper d = new RequestIdDeduper();
        assertThat(d.firstSeen("req-1")).isTrue();
        assertThat(d.firstSeen("req-1")).isFalse();
        assertThat(d.firstSeen("req-2")).isTrue();
    }

    @Test
    void blank_or_null_id_treated_as_first_seen() {
        RequestIdDeduper d = new RequestIdDeduper();
        assertThat(d.firstSeen(null)).isTrue();
        assertThat(d.firstSeen("")).isTrue();
        assertThat(d.firstSeen("   ")).isTrue();
    }
}
