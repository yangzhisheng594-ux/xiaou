package com.openschedule.adapter.xiaou

import com.wangzan101.mika.core.learn.memory.SensitiveFilter
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class XiaouPortsTest {
    @Test fun sensitiveFilterStillBacksMemoryPrivacyCheck() {
        assertNull(SensitiveFilter.hit("我偏好早课"))
        assertNotNull(SensitiveFilter.hit("我的密码是12345678"))
    }
}