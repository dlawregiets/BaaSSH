package com.dlawregiets.baassh.core.transport

import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ssh_jni.c calls onAgentChannel(J)V by name. consumer-rules.pro keeps it from
 * R8 by fully qualified name, and instrumentation tests run unminified, so a
 * rename would silently break agent forwarding in release builds only.
 */
class ConsumerRulesTest {
    private val callbackName = "com.dlawregiets.baassh.core.transport.NativeSsh\$AgentChannelCallback"

    @Test
    fun keepRuleNamesTheNativeAgentCallback() {
        val rules = File("consumer-rules.pro").readText()
        assertTrue("consumer-rules.pro must keep $callbackName", rules.contains(callbackName))
        assertTrue("consumer-rules.pro must keep onAgentChannel(long)", rules.contains("void onAgentChannel(long);"))
    }

    @Test
    fun nativeAgentCallbackKeepsTheNameAndSignatureJniLooksUp() {
        val type = Class.forName(callbackName, false, javaClass.classLoader)
        assertNotNull(type.getMethod("onAgentChannel", Long::class.javaPrimitiveType))
    }
}
