package com.relaysms.app

import com.relaysms.app.data.model.ExtractedFieldConfig
import com.relaysms.app.data.model.RegexRuleEntity
import com.relaysms.app.domain.RegexEngine
import com.relaysms.app.domain.RegexEvaluationResult
import com.relaysms.app.domain.SmsMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegexEngineTest {

    @Test
    fun extractsOtpAndBuiltInMetadata() {
        val fields = listOf(ExtractedFieldConfig("f1", "code", "1", "Extracted Code"))
        val rule = RegexRuleEntity(
            id = "r1",
            name = "Verification Code",
            pattern = "Your verification code is (\\d+)",
            extractedFieldsJson = RegexEngine.encodeFields(fields),
            template = "Rule: {{rule_name}} Sender: {{sender_name}} Phone: {{sender_phone}} Code: {{code}}"
        )
        val meta = SmsMetadata(
            senderPhone = "+1234567890",
            senderName = "Bank",
            receivedTimestamp = 1766601000000L,
            messageId = "SMS-42",
            simSlot = 0,
            rawBody = "Your verification code is 482913. Valid for 5 minutes."
        )

        val result = RegexEngine.evaluate(rule, meta)
        assertTrue(result is RegexEvaluationResult.Matched)
        val matched = result as RegexEvaluationResult.Matched
        assertEquals("482913", matched.extractedFields["code"])
        assertEquals(
            "Rule: Verification Code Sender: Bank Phone: +1234567890 Code: 482913",
            matched.renderedMessage
        )
    }

    @Test
    fun supportsNamedCaptureGroups() {
        val fields = listOf(
            ExtractedFieldConfig("f1", "amount", "amt", "Amount"),
            ExtractedFieldConfig("f2", "merchant", "shop", "Merchant")
        )
        val rule = RegexRuleEntity(
            id = "r2",
            name = "Card Charge",
            pattern = "Charged \\$(?<amt>[\\d.]+) at (?<shop>[A-Za-z0-9 ]+)\\.",
            extractedFieldsJson = RegexEngine.encodeFields(fields),
            template = "Charge {{amount}} at {{merchant}} ({{sim_slot}})"
        )
        val meta = SmsMetadata("+15551234567", null, 1766601000000L, "SMS-99", 1, "Charged $42.50 at Metro Rail.")
        val result = RegexEngine.evaluate(rule, meta) as RegexEvaluationResult.Matched
        assertEquals("42.50", result.extractedFields["amount"])
        assertEquals("Metro Rail", result.extractedFields["merchant"])
        assertEquals("Charge 42.50 at Metro Rail (SIM 2)", result.renderedMessage)
    }

    @Test
    fun handlesInvalidRegexGracefully() {
        val rule = RegexRuleEntity(
            id = "bad",
            name = "Broken",
            pattern = "([unclosed",
            template = "{{raw_body}}"
        )
        val meta = SmsMetadata("+15551234567", null, 0L, "SMS-1", 0, "hello")
        val result = RegexEngine.evaluate(rule, meta)
        assertTrue(result is RegexEvaluationResult.InvalidPattern)
    }

    @Test
    fun validatesAdminPhoneNumbers() {
        assertTrue(RegexEngine.isValidPhoneNumber("+14155550199"))
        assertTrue(RegexEngine.isValidPhoneNumber("+44 20 7946 0958"))
        assertFalse(RegexEngine.isValidPhoneNumber("123"))
        assertFalse(RegexEngine.isValidPhoneNumber("not-a-number"))
    }
}
