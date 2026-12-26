package com.aitutor.context.learning.speech;

import java.util.Map;
import java.util.regex.Pattern;

public final class SpokenArithmetic {
    private static final String DIGITS = "일이삼사오육칠팔구";
    private static final String DIGIT = "[" + DIGITS + "]";
    private static final String NUMBER = "(?:[0-9]+|영|(?=[" + DIGITS + "십백천])"
        + "(?:" + DIGIT + "?천)?(?:" + DIGIT + "?백)?(?:" + DIGIT + "?십)?" + DIGIT + "?)";
    private static final Pattern EXPRESSION = Pattern.compile(
        "(" + NUMBER + ")\\s*(더하기|빼기|곱하기|나누기|[+−*/×÷-])\\s*(" + NUMBER + ")"
            + "((?:\\s*(?:은|는|도|(?:을|를|도)?\\s*(?:풀고 싶어(?:요)?|풀어\\s*줘(?:요)?)))?[.?!…。？！]*)");
    private static final Map<String, String> SYMBOLS = Map.of(
        "더하기", "+", "빼기", "-", "곱하기", "×", "나누기", "÷", "*", "×", "/", "÷", "−", "-");
    private static final Map<Character, Integer> UNITS = Map.of('십', 10, '백', 100, '천', 1000);

    private SpokenArithmetic() {
    }

    public static String normalize(String transcript) {
        var expression = EXPRESSION.matcher(transcript);
        if (!expression.matches()) {
            return transcript;
        }
        String operator = expression.group(2);
        return arabicNumber(expression.group(1)) + " " + SYMBOLS.getOrDefault(operator, operator) + " "
            + arabicNumber(expression.group(3)) + expression.group(4);
    }

    private static String arabicNumber(String number) {
        if (number.charAt(0) >= '0' && number.charAt(0) <= '9') {
            return number;
        }
        if (number.equals("영")) {
            return "0";
        }
        int total = 0;
        int digit = 0;
        for (int i = 0; i < number.length(); i++) {
            char character = number.charAt(i);
            Integer unit = UNITS.get(character);
            if (unit == null) {
                digit = DIGITS.indexOf(character) + 1;
            } else {
                total += (digit == 0 ? 1 : digit) * unit;
                digit = 0;
            }
        }
        return Integer.toString(total + digit);
    }
}
