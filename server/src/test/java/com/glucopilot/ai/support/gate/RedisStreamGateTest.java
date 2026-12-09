package com.glucopilot.ai.support.gate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

@DisplayName("分布式闸门")
class RedisStreamGateTest {

    private StringRedisTemplate redis;
    private RedisStreamGate gate;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        gate = new RedisStreamGate(redis, 200, 1);
    }

    @Test
    @DisplayName("脚本返回 1 表示获得许可")
    void acquireWhenScriptReturnsOne() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(1L);
        assertThat(gate.tryAcquire(9L)).isTrue();
    }

    @Test
    @DisplayName("脚本返回 0 表示配额已满")
    void rejectWhenScriptReturnsZero() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(0L);
        assertThat(gate.tryAcquire(9L)).isFalse();
    }

    @Test
    @DisplayName("脚本返回 null（Redis 异常）按拒绝处理")
    void rejectWhenScriptReturnsNull() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(null);
        assertThat(gate.tryAcquire(9L)).isFalse();
    }

    @Test
    @DisplayName("KEYS 为「全局计数」与「用户租约」两个键")
    @SuppressWarnings("unchecked")
    void usesGlobalAndUserKeys() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString())).thenReturn(1L);
        gate.tryAcquire(42L);

        var captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(redis).execute(any(RedisScript.class), captor.capture(), anyString(), anyString());
        List<String> keys = captor.getValue();
        assertThat(keys).hasSize(2);
        assertThat(keys.get(0)).isEqualTo("glucopilot:ai:stream:active");
        assertThat(keys.get(1)).startsWith("glucopilot:ai:stream:user:42");
    }

    @Test
    @DisplayName("release 走另一条脚本")
    void releaseRunsReleaseScript() {
        when(redis.execute(any(RedisScript.class), anyList())).thenReturn(1L);
        gate.release(42L);
        verify(redis).execute(any(RedisScript.class), anyList());
    }

    @Test
    @DisplayName("模式标识与分布式标记")
    void reportsDistributed() {
        assertThat(gate.mode()).isEqualTo("redis");
        assertThat(gate.distributed()).isTrue();
        assertThat(gate.instanceId()).hasSize(8);
    }

    @Test
    @DisplayName("activeCount 读取失败时返回 0，不影响主流程")
    void activeCountTolerantOfFailure() {
        var ops = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(eq("glucopilot:ai:stream:active"))).thenThrow(new RuntimeException("redis down"));
        assertThat(gate.activeCount()).isZero();
    }
}
