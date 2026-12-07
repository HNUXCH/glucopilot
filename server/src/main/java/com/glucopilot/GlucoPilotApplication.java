package com.glucopilot;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * GlucoPilot 糖航 · 业务中台启动类。
 *
 * <p>模块划分（按领域驱动设计的分包，单体模块化部署，后续可按包拆分为微服务）：</p>
 * <ul>
 *   <li>{@code auth}       —— 双域（运营端 / 患者端）认证与权限</li>
 *   <li>{@code patient}    —— 患者档案与健康信息</li>
 *   <li>{@code device}     —— 血糖仪设备生命周期管理</li>
 *   <li>{@code glucose}    —— 血糖记录与指标分析（TIR / GMI / CV）</li>
 *   <li>{@code community}  —— 糖友社区与 AI 内容审核</li>
 *   <li>{@code reward}     —— 积分体系与积分商城</li>
 *   <li>{@code alert}      —— 异常血糖预警与测糖提醒</li>
 *   <li>{@code ai}         —— AI 健康顾问网关（SSE 透传 / 会话审计 / 内部工具接口）</li>
 *   <li>{@code admin}      —— 运营端看板与系统管理</li>
 * </ul>
 */
@SpringBootApplication
@MapperScan("com.glucopilot.**.mapper")
@EnableCaching
@EnableAsync
@EnableScheduling
public class GlucoPilotApplication {

    public static void main(String[] args) {
        SpringApplication.run(GlucoPilotApplication.class, args);
    }
}
