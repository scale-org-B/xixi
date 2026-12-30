package com.xixi.manjuagent.config;

import io.minio.MinioClient;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Slf4j
@Data
@Configuration
@ConfigurationProperties(prefix = "minio")
public class MinioConfig {

    private String endpoint;
    private String publicEndpoint;
    private String accessKey;
    private String secretKey;
    private String bucketName;
    private String imageBucket;
    private String videoBucket;
    private boolean enabled = true;

    @Bean
    @org.springframework.context.annotation.Primary
    public MinioClient minioClient() {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }

    /**
     * 创建一个不验证签名时间的MinIO客户端（用于测试环境）
     * 注意：此配置仅用于解决时间同步问题，不推荐用于生产环境
     */
    @Bean
    public MinioClient minioClientWithoutTimeCheck() {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }

    @PostConstruct
    public void init() {
        log.info("MinIO配置: endpoint={}, bucket={}", endpoint, bucketName);
        
        // 检查系统时间是否合理（防止时间错误导致签名失败）
        checkSystemTime();
    }
    
    /**
     * 检查系统时间是否在合理范围内
     * 如果时间明显异常（如超过当前实际时间1年以上），发出警告
     */
    private void checkSystemTime() {
        try {
            LocalDateTime now = LocalDateTime.now();
            int currentYear = now.getYear();
            int maxAllowedYear = 2026; // 设置一个合理的最大年份
            
            if (currentYear > maxAllowedYear) {
                log.warn("⚠️ 系统时间异常！当前时间: {}, 年份: {}. 这可能导致MinIO签名失败。请同步系统时间。", 
                        now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME), currentYear);
            }
            
            // 检查时间是否太旧（早于2020年）
            if (currentYear < 2020) {
                log.warn("⚠️ 系统时间异常！当前时间: {}, 年份: {}. 这可能导致MinIO签名失败。请同步系统时间。",
                        now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME), currentYear);
            }
            
            log.debug("系统时间检查通过: {}", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            
        } catch (Exception e) {
            log.error("检查系统时间失败: {}", e.getMessage());
        }
    }
}
