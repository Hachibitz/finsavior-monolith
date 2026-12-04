package br.com.finsavior.monolith.finsavior_monolith.service

import br.com.finsavior.monolith.finsavior_monolith.config.ai.ChatModelFactory
import br.com.finsavior.monolith.finsavior_monolith.config.ai.OpenAiModelConfig
import br.com.finsavior.monolith.finsavior_monolith.model.enums.PlanTypeEnum
import dev.langchain4j.model.openai.OpenAiChatModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ChatModelFactoryTest {
    @Test
    fun `advanced plans disable reasoning for tool calls and basic retains temperature`() {
        val factory = ChatModelFactory("test-key")
        val advanced = factory.forPlan(PlanTypeEnum.STRIPE_PLUS_MONTHLY) as OpenAiChatModel
        val basic = factory.forPlan(PlanTypeEnum.FREE) as OpenAiChatModel
        assertEquals("none", advanced.defaultRequestParameters().reasoningEffort())
        assertEquals(OpenAiModelConfig.SAVI_CHAT_MODEL_PLUS, advanced.defaultRequestParameters().modelName())
        assertEquals(OpenAiModelConfig.DEFAULT_CHAT_MAX_COMPLETION_TOKENS, advanced.defaultRequestParameters().maxCompletionTokens())
        assertNull(basic.defaultRequestParameters().reasoningEffort())
        assertEquals(0.2, basic.defaultRequestParameters().temperature())
    }
}
