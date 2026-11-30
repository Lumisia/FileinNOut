package com.example.WaffleBear.file.upload.storage;

import java.util.Locale;

/** 저장소·브라우저마다 따옴표·대소문자가 다르게 오는 ETag를 같은 모양으로 비교한다. */
public final class ETags {

    private ETags() {
    }

    public static String normalize(String eTag) {
        if (eTag == null) {
            return "";
        }
        String trimmed = eTag.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** 둘 다 값이 있고 같을 때만 true */
    public static boolean same(String left, String right) {
        String a = normalize(left);
        return !a.isEmpty() && a.equals(normalize(right));
    }
}
