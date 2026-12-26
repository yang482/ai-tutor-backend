package com.aitutor.context.learning.speech;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SpokenArithmeticTest {
    // 입력은 OpenAI 전사 모델이 실제로 돌려준 결과다. 숫자 지시가 있는 프롬프트에도 한글 숫자가 그대로 나왔다.
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        삼 더하기 사.               | 3 + 4.
        십이 곱하기 칠은?           | 12 × 7은?
        백 나누기 오 풀어줘.        | 100 ÷ 5 풀어줘.
        영 빼기 구.                 | 0 - 9.
        이십 더하기 삼십오는.       | 20 + 35는.
        사십 더하기 사를 풀고 싶어. | 40 + 4를 풀고 싶어.
        팔 곱하기 육.               | 8 × 6.
        천이백 빼기 삼백.           | 1200 - 300.
        12 * 3                      | 12 × 3
        """)
    void convertsSpokenExpressionToDigitsAndSymbols(String transcript, String expected) {
        assertThat(SpokenArithmetic.normalize(transcript)).isEqualTo(expected);
    }

    // 학생 답이나 수식이 아닌 말은 건드리지 않는다. 숫자만 말한 답(사십이)은 아직 변환하지 않는다.
    @ParameterizedTest
    @ValueSource(strings = {"육 곱하기 칠은 사십삼", "이 문제 풀어줘", "사십이", "삼 더하기 사는 칠이야", "모르겠어요"})
    void keepsAnswersAndOtherSpeechAsSpoken(String transcript) {
        assertThat(SpokenArithmetic.normalize(transcript)).isEqualTo(transcript);
    }
}
