package com.glucopilot.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.system.entity.AppConfig;
import com.glucopilot.system.mapper.AppConfigMapper;
import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 热配置中心。
 *
 * <p>启动时全量加载到内存（配置项 < 100 条），读取零 DB 开销；
 * 写入时同步更新内存与 DB。生产可替换为 Nacos / Apollo，接口保持不变。</p>
 */
@Slf4j
@Service
public class AppConfigService {

    private final AppConfigMapper appConfigMapper;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public AppConfigService(AppConfigMapper appConfigMapper) {
        this.appConfigMapper = appConfigMapper;
    }

    @PostConstruct
    public void load() {
        try {
            List<AppConfig> all = appConfigMapper.selectList(null);
            cache.clear();
            all.forEach(c -> cache.put(c.getConfigKey(), c.getConfigValue()));
            log.info("配置项加载完成，共 {} 项", cache.size());
        } catch (Exception ex) {
            log.warn("配置加载失败，使用默认值: {}", ex.getMessage());
        }
    }

    public String get(String key, String defaultValue) {
        return cache.getOrDefault(key, defaultValue);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String v = cache.get(key);
        return v == null ? defaultValue : Boolean.parseBoolean(v);
    }

    public int getInt(String key, int defaultValue) {
        String v = cache.get(key);
        if (v == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public List<AppConfig> listAll() {
        return appConfigMapper.selectList(new LambdaQueryWrapper<AppConfig>().orderByAsc(AppConfig::getConfigKey));
    }

    public void update(String key, String value) {
        AppConfig config = appConfigMapper.selectOne(
                new LambdaQueryWrapper<AppConfig>().eq(AppConfig::getConfigKey, key));
        if (config == null) {
            config = new AppConfig();
            config.setConfigKey(key);
            config.setConfigValue(value);
            config.setUpdatedAt(java.time.LocalDateTime.now());
            appConfigMapper.insert(config);
        } else {
            config.setConfigValue(value);
            config.setUpdatedAt(java.time.LocalDateTime.now());
            appConfigMapper.updateById(config);
        }
        cache.put(key, value);
    }
}
