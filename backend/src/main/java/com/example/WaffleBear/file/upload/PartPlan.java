package com.example.WaffleBear.file.upload;

/**
 * 파일 하나를 어떻게 나눠 올릴지 정한 계획.
 * <ul>
 *     <li>100MiB 이하: 한 번에 올림 (조각 1개)</li>
 *     <li>그보다 크면 80MiB 조각, 마지막 나머지가 10MiB 이하면 앞 조각에 합침</li>
 * </ul>
 * 마지막 조각만 크기가 달라도 된다(R2·S3 multipart 규칙). 조각 번호는 1부터.
 */
public record PartPlan(long fileSize, int partCount, long partSize) {

    public static final long SINGLE_LIMIT_BYTES = 100L * 1024 * 1024;
    public static final long PART_SIZE_BYTES = 80L * 1024 * 1024;
    public static final long MERGE_TAIL_BYTES = 10L * 1024 * 1024;

    public static PartPlan of(long fileSize) {
        long size = Math.max(0L, fileSize);
        if (size <= SINGLE_LIMIT_BYTES) {
            return new PartPlan(size, 1, size);
        }

        long count = (size + PART_SIZE_BYTES - 1) / PART_SIZE_BYTES;
        long remainder = size % PART_SIZE_BYTES;
        if (count > 1 && remainder > 0 && remainder <= MERGE_TAIL_BYTES) {
            count -= 1;
        }
        return new PartPlan(size, (int) count, PART_SIZE_BYTES);
    }

    public boolean multipart() {
        return partCount > 1;
    }

    public long sizeOf(int partNumber) {
        requireInPlan(partNumber);
        if (partNumber < partCount) {
            return partSize;
        }
        return fileSize - partSize * (partCount - 1L);
    }

    public long offsetOf(int partNumber) {
        requireInPlan(partNumber);
        return partSize * (partNumber - 1L);
    }

    private void requireInPlan(int partNumber) {
        if (partNumber < 1 || partNumber > partCount) {
            throw new IllegalArgumentException("part " + partNumber + " is outside 1.." + partCount);
        }
    }
}
