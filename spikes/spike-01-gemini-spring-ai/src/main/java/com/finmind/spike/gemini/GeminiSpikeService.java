package com.finmind.spike.gemini;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

@Service
public class GeminiSpikeService {

    private final ChatClient chatClient;
    private final DeterministicFinanceTools financeTools;

    public GeminiSpikeService(ChatClient.Builder chatClientBuilder,
                              ChatMemory chatMemory,
                              DeterministicFinanceTools financeTools) {
        this.financeTools = financeTools;
        this.chatClient = chatClientBuilder
                .defaultSystem("""
                        You are FinMind AI CFO (M0 Validation Spike).
                        Use the provided deterministic tools for all financial calculations.
                        Never invent figures. Always state currency (INR) and reporting period.
                        Do not provide buy or sell recommendations.
                        """)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    public ChatResponse askBasic(String conversationId, String prompt) {
        return chatClient.prompt()
                .user(prompt)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .chatResponse();
    }

    public FinancialAnswer askStructuredWithTools(String conversationId, String prompt) {
        return chatClient.prompt()
                .user(prompt)
                .tools(financeTools)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .call()
                .entity(FinancialAnswer.class);
    }
}
