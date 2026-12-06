package com.finance.mvp.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.mvp.rules.RuleEnums.InstrumentType;
import com.finance.mvp.rules.RuleEnums.RuleTier;
import com.finance.mvp.rules.RuleSuggestionProvider.CandidateRuleDto;
import com.finance.mvp.rules.RuleSuggestionProvider.ExistingRuleSummary;
import com.finance.mvp.rules.RuleSuggestionProvider.InvalidAiCandidateException;
import com.finance.mvp.rules.RuleSuggestionProvider.RuleSuggestionContext;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class LlmRuleSuggestionProviderTest {

    @Test
    void callsGeminiWithUntrustedDelimitersAndParsesCandidateJson() throws Exception {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.setProvider("gemini");
        props.setModel("gemini-2.5-flash");
        props.setApiKey("test-key");
        props.setBaseUrl("https://mock-llm.local");

        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        LlmRuleSuggestionProvider provider = new LlmRuleSuggestionProvider(props, mapper, builder.build());

        String innerJson = """
            ```json
            {
              "ruleKey": "ai_kotak_upi_v1",
              "bankName": "KOTAK",
              "tier": "UPI",
              "senderPattern": "(?i).*KOTAK.*",
              "bodyPattern": "(?i)sent\\\\s+rs\\\\.(?P<amount>[0-9,]+(?:\\\\.[0-9]{1,2})?)\\\\s+to\\\\s+(?P<merchant>[a-z0-9._@-]+)",
              "directionDefault": "DEBIT",
              "instrumentType": "UPI",
              "priority": 40,
              "rationale": "Matches Kotak UPI"
            }
            ```
            """;
        String responseJson = mapper.writeValueAsString(java.util.Map.of(
            "candidates", List.of(java.util.Map.of(
                "content", java.util.Map.of(
                    "parts", List.of(java.util.Map.of("text", innerJson))
                )
            ))
        ));

        server.expect(requestTo("https://mock-llm.local/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
            .andExpect(content().string(containsString("<untrusted_sms_body>")))
            .andExpect(content().string(containsString("<previous_validation_error>")))
            .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        RuleSuggestionContext context = new RuleSuggestionContext(
            "JD-KOTAKB-S",
            "Sent Rs.888.88 to merchant@upi",
            "NO_MATCHING_RULE",
            List.of(new ExistingRuleSummary("kotak_old", "KOTAK", RuleTier.BANK_TEMPLATE, "(?i).*KOTAK.*", "old", InstrumentType.BANK_ACCOUNT, 20)),
            "previous syntax error"
        );

        Optional<CandidateRuleDto> candidate = provider.suggestRule(context);

        assertThat(candidate).isPresent();
        assertThat(candidate.get().ruleKey()).isEqualTo("ai_kotak_upi_v1");
        assertThat(candidate.get().tier()).isEqualTo(RuleTier.UPI);
        assertThat(candidate.get().instrumentType()).isEqualTo(InstrumentType.UPI);
        server.verify();
    }

    @Test
    void handlesOctetStreamJsonResponseAndLogsErrorStatusCleanly() throws Exception {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.setProvider("gemini");
        props.setModel("gemini-flash-latest");
        props.setApiKey("secret-api-key-123");
        props.setBaseUrl("https://mock-llm.local");

        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        LlmRuleSuggestionProvider provider = new LlmRuleSuggestionProvider(props, mapper, builder.build());

        String innerJson = """
            {
              "ruleKey": "ai_kotak_octet_v1",
              "bankName": "KOTAK",
              "tier": "UPI",
              "senderPattern": "(?i).*KOTAK.*",
              "bodyPattern": "(?i)sent\\\\s+rs\\\\.(?P<amount>[0-9,]+(?:\\\\.[0-9]{1,2})?)\\\\s+to\\\\s+(?P<merchant>[a-z0-9._@-]+)",
              "directionDefault": "DEBIT",
              "instrumentType": "UPI",
              "priority": 40
            }
            """;
        String responseJson = mapper.writeValueAsString(java.util.Map.of(
            "candidates", List.of(java.util.Map.of(
                "content", java.util.Map.of(
                    "parts", List.of(java.util.Map.of("text", innerJson))
                )
            ))
        ));

        server.expect(requestTo("https://mock-llm.local/v1beta/models/gemini-flash-latest:generateContent?key=secret-api-key-123"))
            .andRespond(withSuccess(responseJson.getBytes(java.nio.charset.StandardCharsets.UTF_8), MediaType.APPLICATION_OCTET_STREAM));

        RuleSuggestionContext context = new RuleSuggestionContext(
            "JD-KOTAKB-S",
            "Sent Rs.888.88 to merchant@upi",
            "NO_MATCHING_RULE",
            List.of()
        );

        Optional<CandidateRuleDto> candidate = provider.suggestRule(context);
        assertThat(candidate).isPresent();
        assertThat(candidate.get().ruleKey()).isEqualTo("ai_kotak_octet_v1");
        server.verify();
    }

    @Test
    void throwsInvalidAiCandidateExceptionOnMalformedJsonOrUnsupportedEnum() throws Exception {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.setProvider("gemini");
        props.setModel("gemini-2.5-flash");
        props.setApiKey("test-key");
        props.setBaseUrl("https://mock-llm.local");

        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        LlmRuleSuggestionProvider provider = new LlmRuleSuggestionProvider(props, mapper, builder.build());

        String badEnumJson = """
            {
              "ruleKey": "ai_kotak_card_v1",
              "bankName": "KOTAK",
              "tier": "BANK_TEMPLATE",
              "senderPattern": "(?i).*KOTAK.*",
              "bodyPattern": "(?i)spent\\\\s+rs\\\\.(?P<amount>[0-9]+)\\\\s+at\\\\s+(?P<merchant>[a-z]+)",
              "directionDefault": "DEBIT",
              "instrumentType": "DEBIT_CARD",
              "priority": 40
            }
            """;
        String badEnumEnvelope = mapper.writeValueAsString(java.util.Map.of(
            "candidates", List.of(java.util.Map.of(
                "content", java.util.Map.of(
                    "parts", List.of(java.util.Map.of("text", badEnumJson))
                )
            ))
        ));
        server.expect(requestTo("https://mock-llm.local/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
            .andRespond(withSuccess(badEnumEnvelope, MediaType.APPLICATION_JSON));

        RuleSuggestionContext context = new RuleSuggestionContext("JD-KOTAKB-S", "Spent Rs.888 at Store", "NO_MATCHING_RULE", List.of());

        String malformedEnvelope = mapper.writeValueAsString(java.util.Map.of(
            "candidates", List.of(java.util.Map.of(
                "content", java.util.Map.of(
                    "parts", List.of(java.util.Map.of("text", "{not valid json"))
                )
            ))
        ));
        server.expect(requestTo("https://mock-llm.local/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
            .andRespond(withSuccess(malformedEnvelope, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> provider.suggestRule(context))
            .isInstanceOf(InvalidAiCandidateException.class)
            .hasMessageContaining("DEBIT_CARD")
            .hasMessageContaining("CREDIT_CARD");

        assertThatThrownBy(() -> provider.suggestRule(context))
            .isInstanceOf(InvalidAiCandidateException.class);
        server.verify();
    }
}
