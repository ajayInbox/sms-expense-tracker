package com.tracker.parser

import com.google.common.truth.Truth.assertThat
import com.tracker.parser.model.ParserRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class FallbackRulesRe2Test {

    @Serializable
    private data class RuleBundle(val bundleVersion: Int, val rules: List<ParserRule>)

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `all bundled fallback rules compile cleanly with RE2J and include amount capture group`() {
        val jsonText = javaClass.classLoader.getResource("parser_rules_fallback_v1.json")!!.readText()
        val bundle = json.decodeFromString<RuleBundle>(jsonText)

        assertThat(bundle.rules.size).isAtLeast(15)
        bundle.rules.forEach { rule ->
            assertThat(SmsParserEngine.isValidRe2Rule(rule)).isTrue()
        }
    }
}
