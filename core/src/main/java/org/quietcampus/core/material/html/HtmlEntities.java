package org.quietcampus.core.material.html;

import java.util.HashMap;
import java.util.Map;

/** Strict, finite HTML character-reference table. Unknown or malformed references fail closed. */
final class HtmlEntities {
    private static final Map<String, String> NAMED = named();

    private HtmlEntities() {
    }

    static String decode(String text) {
        var decoded = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ) {
            char c = text.charAt(i);
            if (c != '&') {
                decoded.append(c);
                i++;
                continue;
            }
            if (i + 1 >= text.length()) {
                decoded.append('&');
                break;
            }
            char next = text.charAt(i + 1);
            if (next == '#') {
                int value = numeric(text, i + 2);
                int end = text.indexOf(';', i + 2);
                if (end < 0 || !validCodePoint(value)) throw invalid();
                decoded.appendCodePoint(value);
                i = end + 1;
            } else if (isAsciiLetter(next)) {
                int end = i + 1;
                while (end < text.length()
                        && (isAsciiLetter(text.charAt(end)) || isAsciiDigit(text.charAt(end)))) {
                    end++;
                }
                if (end >= text.length() || text.charAt(end) != ';') throw invalid();
                String value = NAMED.get(text.substring(i + 1, end));
                if (value == null) throw invalid();
                for (int j = 0; j < value.length(); ) {
                    int codePoint = value.codePointAt(j);
                    if (!validCodePoint(codePoint)) throw invalid();
                    decoded.appendCodePoint(codePoint);
                    j += Character.charCount(codePoint);
                }
                i = end + 1;
            } else {
                // A literal ampersand is safe only when it cannot begin a reference.
                decoded.append('&');
                i++;
            }
        }
        return decoded.toString();
    }

    private static int numeric(String text, int start) {
        int at = start;
        int base = 10;
        if (at < text.length() && (text.charAt(at) == 'x' || text.charAt(at) == 'X')) {
            base = 16;
            at++;
        }
        int digits = 0;
        long value = 0;
        while (at < text.length()) {
            int digit = digit(text.charAt(at));
            if (digit < 0 || digit >= base) break;
            if (value > (0x10FFFFL - digit) / base) throw invalid();
            value = value * base + digit;
            at++;
            digits++;
        }
        if (digits == 0 || at >= text.length() || text.charAt(at) != ';') throw invalid();
        return (int) value;
    }

    private static int digit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static boolean validCodePoint(int codePoint) {
        if (codePoint < 0 || codePoint > Character.MAX_CODE_POINT) return false;
        if (Character.isSurrogate((char) codePoint) && codePoint <= 0xFFFF) return false;
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL -> codePoint == '\t' || codePoint == '\n';
            case Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR,
                 Character.PARAGRAPH_SEPARATOR -> false;
            default -> true;
        };
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static Map<String, String> named() {
        var entities = new HashMap<String, String>();
        entities.put("amp", "&");
        entities.put("lt", "<");
        entities.put("gt", ">");
        entities.put("quot", "\"");
        entities.put("apos", "'");
        entities.put("nbsp", "\u00A0");
        entities.put("ensp", "\u2002");
        entities.put("emsp", "\u2003");
        entities.put("thinsp", "\u2009");
        entities.put("copy", "\u00A9");
        entities.put("reg", "\u00AE");
        entities.put("trade", "\u2122");
        entities.put("hellip", "\u2026");
        entities.put("mdash", "\u2014");
        entities.put("ndash", "\u2013");
        entities.put("laquo", "\u00AB");
        entities.put("raquo", "\u00BB");
        entities.put("ldquo", "\u201C");
        entities.put("rdquo", "\u201D");
        entities.put("lsquo", "\u2018");
        entities.put("rsquo", "\u2019");
        entities.put("bull", "\u2022");
        entities.put("middot", "\u00B7");
        entities.put("deg", "\u00B0");
        entities.put("plusmn", "\u00B1");
        entities.put("times", "\u00D7");
        entities.put("divide", "\u00F7");
        entities.put("minus", "\u2212");
        entities.put("sup1", "\u00B9");
        entities.put("sup2", "\u00B2");
        entities.put("sup3", "\u00B3");
        entities.put("frac12", "\u00BD");
        entities.put("frac14", "\u00BC");
        entities.put("frac34", "\u00BE");
        entities.put("euro", "\u20AC");
        entities.put("pound", "\u00A3");
        entities.put("yen", "\u00A5");
        entities.put("cent", "\u00A2");
        entities.put("sect", "\u00A7");
        entities.put("para", "\u00B6");
        entities.put("permil", "\u2030");
        entities.put("prime", "\u2032");
        entities.put("Prime", "\u2033");
        entities.put("dagger", "\u2020");
        entities.put("Dagger", "\u2021");
        entities.put("le", "\u2264");
        entities.put("ge", "\u2265");
        entities.put("ne", "\u2260");
        entities.put("asymp", "\u2248");
        entities.put("equiv", "\u2261");
        entities.put("infin", "\u221E");
        entities.put("sum", "\u2211");
        entities.put("prod", "\u220F");
        entities.put("radic", "\u221A");
        entities.put("int", "\u222B");
        entities.put("there4", "\u2234");
        entities.put("sim", "\u223C");
        entities.put("cong", "\u2245");
        entities.put("prop", "\u221D");
        entities.put("part", "\u2202");
        entities.put("nabla", "\u2207");
        entities.put("isin", "\u2208");
        entities.put("notin", "\u2209");
        entities.put("sub", "\u2282");
        entities.put("sup", "\u2283");
        entities.put("nsub", "\u2284");
        entities.put("sube", "\u2286");
        entities.put("supe", "\u2287");
        entities.put("oplus", "\u2295");
        entities.put("otimes", "\u2297");
        entities.put("perp", "\u22A5");
        entities.put("sdot", "\u22C5");
        entities.put("larr", "\u2190");
        entities.put("uarr", "\u2191");
        entities.put("rarr", "\u2192");
        entities.put("darr", "\u2193");
        entities.put("harr", "\u2194");
        entities.put("alpha", "\u03B1");
        entities.put("beta", "\u03B2");
        entities.put("gamma", "\u03B3");
        entities.put("delta", "\u03B4");
        entities.put("epsilon", "\u03B5");
        entities.put("zeta", "\u03B6");
        entities.put("eta", "\u03B7");
        entities.put("theta", "\u03B8");
        entities.put("iota", "\u03B9");
        entities.put("kappa", "\u03BA");
        entities.put("lambda", "\u03BB");
        entities.put("mu", "\u03BC");
        entities.put("nu", "\u03BD");
        entities.put("xi", "\u03BE");
        entities.put("omicron", "\u03BF");
        entities.put("pi", "\u03C0");
        entities.put("rho", "\u03C1");
        entities.put("sigma", "\u03C3");
        entities.put("tau", "\u03C4");
        entities.put("upsilon", "\u03C5");
        entities.put("phi", "\u03C6");
        entities.put("chi", "\u03C7");
        entities.put("psi", "\u03C8");
        entities.put("omega", "\u03C9");
        entities.put("Alpha", "\u0391");
        entities.put("Beta", "\u0392");
        entities.put("Gamma", "\u0393");
        entities.put("Delta", "\u0394");
        entities.put("Epsilon", "\u0395");
        entities.put("Zeta", "\u0396");
        entities.put("Eta", "\u0397");
        entities.put("Theta", "\u0398");
        entities.put("Iota", "\u0399");
        entities.put("Kappa", "\u039A");
        entities.put("Lambda", "\u039B");
        entities.put("Mu", "\u039C");
        entities.put("Nu", "\u039D");
        entities.put("Xi", "\u039E");
        entities.put("Omicron", "\u039F");
        entities.put("Pi", "\u03A0");
        entities.put("Rho", "\u03A1");
        entities.put("Sigma", "\u03A3");
        entities.put("Tau", "\u03A4");
        entities.put("Upsilon", "\u03A5");
        entities.put("Phi", "\u03A6");
        entities.put("Chi", "\u03A7");
        entities.put("Psi", "\u03A8");
        entities.put("Omega", "\u03A9");
        entities.put("agrave", "\u00E0");
        entities.put("aacute", "\u00E1");
        entities.put("acirc", "\u00E2");
        entities.put("atilde", "\u00E3");
        entities.put("auml", "\u00E4");
        entities.put("aring", "\u00E5");
        entities.put("aelig", "\u00E6");
        entities.put("ccedil", "\u00E7");
        entities.put("egrave", "\u00E8");
        entities.put("eacute", "\u00E9");
        entities.put("ecirc", "\u00EA");
        entities.put("euml", "\u00EB");
        entities.put("igrave", "\u00EC");
        entities.put("iacute", "\u00ED");
        entities.put("icirc", "\u00EE");
        entities.put("iuml", "\u00EF");
        entities.put("ntilde", "\u00F1");
        entities.put("ograve", "\u00F2");
        entities.put("oacute", "\u00F3");
        entities.put("ocirc", "\u00F4");
        entities.put("otilde", "\u00F5");
        entities.put("ouml", "\u00F6");
        entities.put("oslash", "\u00F8");
        entities.put("ugrave", "\u00F9");
        entities.put("uacute", "\u00FA");
        entities.put("ucirc", "\u00FB");
        entities.put("uuml", "\u00FC");
        entities.put("yacute", "\u00FD");
        entities.put("yuml", "\u00FF");
        entities.put("szlig", "\u00DF");
        entities.put("Agrave", "\u00C0");
        entities.put("Aacute", "\u00C1");
        entities.put("Acirc", "\u00C2");
        entities.put("Atilde", "\u00C3");
        entities.put("Auml", "\u00C4");
        entities.put("Aring", "\u00C5");
        entities.put("AElig", "\u00C6");
        entities.put("Ccedil", "\u00C7");
        entities.put("Egrave", "\u00C8");
        entities.put("Eacute", "\u00C9");
        entities.put("Ecirc", "\u00CA");
        entities.put("Euml", "\u00CB");
        entities.put("Igrave", "\u00CC");
        entities.put("Iacute", "\u00CD");
        entities.put("Icirc", "\u00CE");
        entities.put("Iuml", "\u00CF");
        entities.put("Ntilde", "\u00D1");
        entities.put("Ograve", "\u00D2");
        entities.put("Oacute", "\u00D3");
        entities.put("Ocirc", "\u00D4");
        entities.put("Otilde", "\u00D5");
        entities.put("Ouml", "\u00D6");
        entities.put("Oslash", "\u00D8");
        entities.put("Ugrave", "\u00D9");
        entities.put("Uacute", "\u00DA");
        entities.put("Ucirc", "\u00DB");
        entities.put("Uuml", "\u00DC");
        entities.put("Yacute", "\u00DD");
        return Map.copyOf(entities);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid HTML entity");
    }
}
