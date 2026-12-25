package com.dristi.app

import com.dristi.app.core.log.Log
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogRedactionTest {

    @Test
    fun redactRemovesRegisteredSecretAndCommonTokens() {
        Log.setSecret("my-super-secret-value")
        val input = "key=my-super-secret-value Authorization: Bearer abc123.xyz api-subscription-key: tok987"
        val result = Log.redact(input)

        assertFalse(result.contains("my-super-secret-value"))
        assertFalse(result.contains("abc123.xyz"))
        assertFalse(result.contains("tok987"))
        assertTrue(result.contains("[REDACTED]"))
        Log.setSecret(null)
    }
}
