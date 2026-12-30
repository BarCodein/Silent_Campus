package org.quietcampus.yuketang;

/** Stable opaque identifiers used inside the synthetic protocol and local keys. */
final class Identifiers {
    private Identifiers() {
    }

    static boolean isValid(String value) {
        if (value == null) {
            return false;
        }
        int length = value.length();
        if (length < 1 || length > 128) {
            return false;
        }
        int first = value.codePointAt(0);
        if (!isAsciiAlphanumeric(first)) {
            return false;
        }
        for (int index = Character.charCount(first); index < length; ) {
            int codePoint = value.codePointAt(index);
            if (!isAsciiAlphanumeric(codePoint) && codePoint != '.' && codePoint != '_'
                    && codePoint != '~' && codePoint != '-') {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    static String require(String value, String what) {
        if (!isValid(value)) {
            throw new IllegalArgumentException("Invalid " + what);
        }
        return value;
    }

    private static boolean isAsciiAlphanumeric(int codePoint) {
        return (codePoint >= 'a' && codePoint <= 'z')
                || (codePoint >= 'A' && codePoint <= 'Z')
                || (codePoint >= '0' && codePoint <= '9');
    }
}
