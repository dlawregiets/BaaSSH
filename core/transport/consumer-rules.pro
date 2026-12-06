# The native layer calls back into Kotlin by name (ssh_jni.c on_auth_agent):
# GetMethodID(cls, "onAgentChannel", "(J)V"). Nothing in Kotlin calls it, so
# without these rules R8 strips or merges the method and forwarded agent
# channels are accepted but never served.
-keep interface com.dlawregiets.baassh.core.transport.NativeSsh$AgentChannelCallback { *; }
-keep class * implements com.dlawregiets.baassh.core.transport.NativeSsh$AgentChannelCallback {
    void onAgentChannel(long);
}

# Same for the Keystore signer (ssh_jni.c sign_with_java): GetMethodID(cls, "sign", "([B)[B").
-keep interface com.dlawregiets.baassh.core.transport.SshSigner { *; }
-keep class * implements com.dlawregiets.baassh.core.transport.SshSigner {
    byte[] sign(byte[]);
}
