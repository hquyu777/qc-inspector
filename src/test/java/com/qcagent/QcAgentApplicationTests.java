package com.qcagent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class QcAgentApplicationTests {

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    @Test
    void testChatClientCall() {
        ChatClient chatClient = chatClientBuilder.build();

        String a = chatClient.prompt().user("用一句话说明什么是 RAG").call().content();
        System.out.println(a);
        assertNotNull(a);
    }
}
