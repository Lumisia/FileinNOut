package com.example.WaffleBear.file.upload;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PartPlanTest {

    private static final long MIB = 1024L * 1024L;

    // 런북 S3 시험 크기 + 무료·유료 상한
    @ParameterizedTest(name = "{0}MiB+{1}B → {2}조각, 마지막 {3}MiB+{4}B")
    @CsvSource({
            "1,     0, 1,  1,  0",
            "100,   0, 1,  100, 0",
            "100,   1, 2,  20, 1",
            "160,   1, 2,  80, 1",
            "171,   0, 3,  11, 0",
            "20480, 0, 256, 80, 0",
    })
    void planFollowsPartitionRules(long mib, long extraBytes, int expectedCount, long lastMib, long lastExtra) {
        long fileSize = mib * MIB + extraBytes;

        PartPlan plan = PartPlan.of(fileSize);

        assertThat(plan.partCount()).isEqualTo(expectedCount);
        assertThat(plan.multipart()).isEqualTo(expectedCount > 1);
        assertThat(plan.sizeOf(expectedCount)).isEqualTo(lastMib * MIB + lastExtra);
        long total = 0;
        for (int partNumber = 1; partNumber <= expectedCount; partNumber++) {
            total += plan.sizeOf(partNumber);
        }
        assertThat(total).isEqualTo(fileSize);
    }

    @Test
    void nonLastPartsAreEightyMib() {
        PartPlan plan = PartPlan.of(171 * MIB);

        assertThat(plan.partSize()).isEqualTo(80 * MIB);
        assertThat(plan.sizeOf(1)).isEqualTo(80 * MIB);
        assertThat(plan.sizeOf(2)).isEqualTo(80 * MIB);
    }

    @Test
    void offsetsFollowPartSize() {
        PartPlan plan = PartPlan.of(171 * MIB);

        assertThat(plan.offsetOf(1)).isZero();
        assertThat(plan.offsetOf(2)).isEqualTo(80 * MIB);
        assertThat(plan.offsetOf(3)).isEqualTo(160 * MIB);
    }

    @Test
    void rejectsPartNumberOutsidePlan() {
        PartPlan plan = PartPlan.of(171 * MIB);

        assertThatThrownBy(() -> plan.sizeOf(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plan.sizeOf(4)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyFileIsSinglePart() {
        PartPlan plan = PartPlan.of(0);

        assertThat(plan.partCount()).isEqualTo(1);
        assertThat(plan.multipart()).isFalse();
        assertThat(plan.sizeOf(1)).isZero();
    }
}
