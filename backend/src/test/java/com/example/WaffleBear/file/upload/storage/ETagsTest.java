package com.example.WaffleBear.file.upload.storage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ETagsTest {

    @Test
    void removesQuotesAndLowercases() {
        assertThat(ETags.normalize("\"ABC123\"")).isEqualTo("abc123");
        assertThat(ETags.normalize(" \"abc\" ")).isEqualTo("abc");
    }

    @Test
    void keepsPlainValue() {
        assertThat(ETags.normalize("abc")).isEqualTo("abc");
    }

    @Test
    void nullOrBlankBecomesEmpty() {
        assertThat(ETags.normalize(null)).isEmpty();
        assertThat(ETags.normalize("  ")).isEmpty();
    }

    @Test
    void sameIgnoresQuotesAndCase() {
        assertThat(ETags.same("\"ABC\"", "abc")).isTrue();
        assertThat(ETags.same("abc", "abd")).isFalse();
        assertThat(ETags.same(null, "")).isFalse();
    }
}
