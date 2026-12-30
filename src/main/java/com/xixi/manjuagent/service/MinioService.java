package com.xixi.manjuagent.service;

import com.xixi.manjuagent.config.MinioConfig;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.SetBucketPolicyArgs;
import io.minio.http.Method;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class MinioService {

    private final MinioClient minioClient;
    private final MinioConfig minioConfig;

    public void initBucket(String bucketName) {
        // 添加关键日志：记录当前系统时间和配置信息
        log.debug("========== MinIO 连接诊断 ==========");
        log.debug("系统当前时间：{}", java.time.LocalDateTime.now());
        log.debug("系统 UTC 时间：{}", java.time.Instant.now());
        log.debug("MinIO 端点：{}", minioConfig.getEndpoint());
        log.debug("MinIO AccessKey: {}", maskKey(minioConfig.getAccessKey()));
        log.debug("MinIO Bucket: {}", bucketName);
        log.debug("=======================================");
        
        try {
            log.info("开始初始化 Bucket: {}", bucketName);
            boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
            if (!exists) {
                minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
                log.info("创建 Bucket 成功：{}", bucketName);
            } else {
                log.info("Bucket 已存在：{}", bucketName);
            }
            
            // 设置 bucket 为公开访问
            setBucketPublic(bucketName);
        } catch (Exception e) {
            log.error("初始化 Bucket 失败：{}", e.getMessage());
            log.error("异常类型：{}", e.getClass().getName());
            log.error("异常堆栈:", e);
            handleMinioSignatureError(e);
        }
    }
    
    /**
     * 设置 bucket 为公开访问
     */
    public void setBucketPublic(String bucketName) {
        try {
            // JSON 格式的 bucket policy，允许所有用户读取
            String policy = """
                {
                    "Version": "2012-10-17",
                    "Statement": [
                        {
                            "Effect": "Allow",
                            "Principal": {"AWS": ["*"]},
                            "Action": ["s3:GetObject", "s3:GetObjectVersion"],
                            "Resource": ["arn:aws:s3:::%s/*"]
                        }
                    ]
                }
                """.formatted(bucketName);
            
            minioClient.setBucketPolicy(SetBucketPolicyArgs.builder()
                    .bucket(bucketName)
                    .config(policy)
                    .build());
            
            log.info("Bucket %s 已设置为公开访问".formatted(bucketName));
        } catch (Exception e) {
            log.warn("设置 Bucket 公开访问失败：{}，图片可能需要使用预签名 URL 访问", e.getMessage());
        }
    }
    
    /**
     * 处理 MinIO 签名错误，提供更明确的错误提示
     */
    private void handleMinioSignatureError(Exception e) {
        String message = e.getMessage();
        if (message != null && message.contains("signature")) {
            log.error("❌ MinIO 签名错误！可能的原因：");
            log.error("   1. Access Key 或 Secret Key 不正确");
            log.error("   2. 系统时间与 MinIO 服务器时间不同步（时间差超过 15 分钟）");
            log.error("   3. MinIO 服务端配置问题");
            log.error("   建议：检查 MinIO 配置，同步系统时间，验证密钥正确性");
            
            // 添加详细诊断信息
            log.error("📊 详细诊断信息:");
            log.error("   - 系统时间：{}", java.time.LocalDateTime.now());
            log.error("   - UTC 时间：{}", java.time.Instant.now());
            log.error("   - MinIO 端点：{}", minioConfig.getEndpoint());
            log.error("   - AccessKey 是否为空：{}", minioConfig.getAccessKey() == null || minioConfig.getAccessKey().isEmpty());
            log.error("   - SecretKey 是否为空：{}", minioConfig.getSecretKey() == null || minioConfig.getSecretKey().isEmpty());
        }
    }
    
    /**
     * 掩码显示密钥（保护敏感信息）
     */
    private String maskKey(String key) {
        if (key == null || key.length() <= 4) {
            return "******";
        }
        return key.substring(0, 4) + "******";
    }

    public String uploadImage(MultipartFile file) {
        return uploadFile(file, minioConfig.getImageBucket());
    }

    public String uploadVideo(MultipartFile file) {
        return uploadFile(file, minioConfig.getVideoBucket());
    }

    public String uploadFile(MultipartFile file, String bucketName) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        try {
            initBucket(bucketName);
            
            String originalFilename = file.getOriginalFilename();
            String extension = "";
            if (originalFilename != null && originalFilename.contains(".")) {
                extension = originalFilename.substring(originalFilename.lastIndexOf("."));
            }
            
            String objectName = UUID.randomUUID().toString() + extension;

            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .stream(file.getInputStream(), file.getSize(), -1)
                    .contentType(file.getContentType())
                    .build());

            log.info("文件上传成功：bucket={}, object={}", bucketName, objectName);
            return objectName;
        } catch (Exception e) {
            log.error("文件上传失败：{}", e.getMessage());
            throw new RuntimeException("文件上传失败", e);
        }
    }

    public String uploadFile(InputStream inputStream, String filename, String contentType, long size) {
        return uploadFile(inputStream, filename, contentType, size, minioConfig.getImageBucket());
    }

    public String uploadVideo(InputStream inputStream, String filename, String contentType, long size) {
        return uploadFile(inputStream, filename, contentType, size, minioConfig.getVideoBucket());
    }

    private String uploadFile(InputStream inputStream, String filename, String contentType, long size, String bucketName) {
        try {
            initBucket(bucketName);

            // 使用传入的 filename 作为 objectName（包含完整路径）
            String objectName = filename;

            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .stream(inputStream, size, -1)
                    .contentType(contentType)
                    .build());

            log.info("文件上传成功：bucket={}, object={}", bucketName, objectName);
            return objectName;
        } catch (Exception e) {
            log.error("文件上传失败：{}", e.getMessage());
            throw new RuntimeException("文件上传失败", e);
        }
    }

    public InputStream downloadFile(String bucketName, String objectName) {
        try {
            return minioClient.getObject(GetObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .build());
        } catch (Exception e) {
            log.error("文件下载失败：{}", e.getMessage());
            throw new RuntimeException("文件下载失败", e);
        }
    }

    public InputStream downloadImage(String objectName) {
        return downloadFile(minioConfig.getImageBucket(), objectName);
    }

    public void deleteFile(String bucketName, String objectName) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .build());
            log.info("文件删除成功：bucket={}, object={}", bucketName, objectName);
        } catch (Exception e) {
            log.error("文件删除失败：{}", e.getMessage());
            throw new RuntimeException("文件删除失败", e);
        }
    }

    public void deleteImage(String objectName) {
        deleteFile(minioConfig.getImageBucket(), objectName);
    }

    public void deleteVideo(String objectName) {
        deleteFile(minioConfig.getVideoBucket(), objectName);
    }

    public String getPresignedUrl(String bucketName, String objectName, int expiresMinutes) {
        try {
            String presignedUrl = minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucketName)
                    .object(objectName)
                    .expiry(expiresMinutes, TimeUnit.MINUTES)
                    .build());
            
            String publicEndpoint = minioConfig.getPublicEndpoint();
            String internalEndpoint = minioConfig.getEndpoint();
            
            // 如果public-endpoint可外部访问，替换为public-endpoint
            if (publicEndpoint != null && !publicEndpoint.isEmpty() && isExternallyAccessible(publicEndpoint)) {
                presignedUrl = presignedUrl.replace(internalEndpoint, publicEndpoint);
                log.debug("预签名URL已替换为public-endpoint: {}", presignedUrl);
            } else {
                // public-endpoint不可访问，保留内部地址的预签名URL
                log.debug("public-endpoint不可外部访问，返回内部预签名URL: {}", presignedUrl);
            }
            
            return presignedUrl;
        } catch (Exception e) {
            log.error("获取预签名 URL 失败：{}", e.getMessage());
            throw new RuntimeException("获取预签名 URL 失败", e);
        }
    }

    /**
     * 获取图片的公开访问URL（用于前端展示）
     */
    public String getImageUrl(String objectName) {
        return getPublicUrl(objectName);
    }

    /**
     * 获取视频的公开访问URL（用于前端展示）
     * 如果public-endpoint不可外部访问，则返回预签名URL
     */
    public String getVideoUrl(String objectName) {
        String publicEndpoint = minioConfig.getPublicEndpoint();
        
        // 检查public-endpoint是否外部可访问
        if (isExternallyAccessible(publicEndpoint)) {
            return String.format("%s/%s/%s", publicEndpoint, minioConfig.getVideoBucket(), objectName);
        } else {
            // 返回预签名URL
            return getPresignedUrl(minioConfig.getVideoBucket(), objectName, 60);
        }
    }

    /**
     * 获取图片的公开访问URL
     * 如果public-endpoint不可外部访问，则返回预签名URL
     */
    public String getPublicUrl(String objectName) {
        String publicEndpoint = minioConfig.getPublicEndpoint();
        
        // 检查public-endpoint是否外部可访问
        if (isExternallyAccessible(publicEndpoint)) {
            return String.format("%s/%s/%s", publicEndpoint, minioConfig.getImageBucket(), objectName);
        } else {
            // 返回预签名URL
            return getPresignedUrl(minioConfig.getImageBucket(), objectName, 60);
        }
    }

    /**
     * 获取图片的预签名URL（用于外部API访问，如视频生成API）
     * 预签名URL可以在指定时间内被外部服务访问
     */
    public String getImagePresignedUrl(String objectName) {
        return getPresignedUrl(minioConfig.getImageBucket(), objectName, 30);
    }

    /**
     * 获取视频的预签名URL（用于外部API访问）
     */
    public String getVideoPresignedUrl(String objectName) {
        return getPresignedUrl(minioConfig.getVideoBucket(), objectName, 30);
    }

    /**
     * 获取可被外部API访问的URL
     * 如果public-endpoint是外部可访问的，则返回公开URL；否则返回预签名URL
     */
    public String getExternallyAccessibleUrl(String bucketName, String objectName) {
        String publicEndpoint = minioConfig.getPublicEndpoint();
        
        // 检查public-endpoint是否外部可访问
        if (isExternallyAccessible(publicEndpoint)) {
            // 使用公开URL
            String endpoint = publicEndpoint;
            return String.format("%s/%s/%s", endpoint, bucketName, objectName);
        } else {
            // 使用预签名URL
            return getPresignedUrl(bucketName, objectName, 30);
        }
    }

    /**
     * 获取图片的外部可访问URL
     */
    public String getExternallyAccessibleImageUrl(String objectName) {
        return getExternallyAccessibleUrl(minioConfig.getImageBucket(), objectName);
    }

    /**
     * 获取视频的外部可访问URL
     */
    public String getExternallyAccessibleVideoUrl(String objectName) {
        return getExternallyAccessibleUrl(minioConfig.getVideoBucket(), objectName);
    }

    /**
     * 判断URL是否外部可访问
     */
    private boolean isExternallyAccessible(String endpoint) {
        if (endpoint == null || endpoint.isEmpty()) {
            return false;
        }
        // 本地地址不可访问
        if (endpoint.contains("localhost") || endpoint.contains("127.0.0.1")) {
            return false;
        }
        // Docker内部网络地址不可访问
        if (endpoint.contains("minio:") || endpoint.contains("docker") || endpoint.contains("internal")) {
            return false;
        }
        // 检查是否有公网IP或域名
        try {
            URL url = new URL(endpoint);
            String host = url.getHost();
            // 检查是否是公网IP或域名
            return !host.equals("localhost") && !host.startsWith("192.168.") 
                    && !host.startsWith("10.") && !host.startsWith("172.16.") 
                    && !host.equals("minio");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 直接上传字节数组到 MinIO，返回公开访问 URL
     */
    public String uploadBytes(byte[] data, String fileExtension) {
        try {
            String bucketName = minioConfig.getImageBucket();
            initBucket(bucketName);

            String ext = (fileExtension != null && !fileExtension.isEmpty()) ? fileExtension : "png";
            String objectName = UUID.randomUUID().toString() + "." + ext;

            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .stream(new ByteArrayInputStream(data), data.length, -1)
                    .contentType("image/" + ext)
                    .build());

            log.info("字节上传成功：object={}, size={}bytes", objectName, data.length);
            return getPublicUrl(objectName);
        } catch (Exception e) {
            log.error("字节上传失败：{}", e.getMessage());
            throw new RuntimeException("字节上传失败", e);
        }
    }

    /**
     * 上传视频字节数据，返回公开访问 URL
     */
    public String uploadVideoBytes(byte[] data, String fileExtension) {
        try {
            String bucketName = minioConfig.getVideoBucket();
            initBucket(bucketName);

            String ext = (fileExtension != null && !fileExtension.isEmpty()) ? fileExtension : "mp4";
            String objectName = UUID.randomUUID().toString() + "." + ext;

            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .stream(new ByteArrayInputStream(data), data.length, -1)
                    .contentType("video/" + ext)
                    .build());

            log.info("视频字节上传成功：object={}, size={}bytes", objectName, data.length);
            
            // 返回公开访问 URL
            String endpoint = minioConfig.getPublicEndpoint() != null && !minioConfig.getPublicEndpoint().isEmpty() 
                    ? minioConfig.getPublicEndpoint() 
                    : minioConfig.getEndpoint();
            return String.format("%s/%s/%s", endpoint, bucketName, objectName);
        } catch (Exception e) {
            log.error("视频字节上传失败：{}", e.getMessage());
            throw new RuntimeException("视频字节上传失败", e);
        }
    }

    /**
     * 从 MinIO 直接下载对象为字节数组（不经过 HTTP）
     */
    public byte[] downloadBytes(String bucketName, String objectName) {
        try {
            InputStream is = downloadFile(bucketName, objectName);
            byte[] data = is.readAllBytes();
            is.close();
            return data;
        } catch (Exception e) {
            log.error("MinIO直接下载失败：bucket={}, object={}, error={}", bucketName, objectName, e.getMessage());
            throw new RuntimeException("MinIO直接下载失败", e);
        }
    }

    /**
     * 尝试从 MinIO URL 中解析并直接下载对象，如果 URL 不是 MinIO 地址则返回 null
     */
    public byte[] tryDownloadFromMinioUrl(String url) {
        try {
            java.net.URL parsed = new java.net.URL(url);
            String path = parsed.getPath();
            if (path == null || path.isEmpty() || !path.startsWith("/")) {
                return null;
            }
            // 路径格式: /bucketName/objectName
            String[] parts = path.substring(1).split("/", 2);
            if (parts.length < 2) {
                return null;
            }
            String bucketName = parts[0];
            String objectName = parts[1];
            // 检查是否是已知的 MinIO bucket
            if (!bucketName.equals(minioConfig.getImageBucket())
                    && !bucketName.equals(minioConfig.getVideoBucket())
                    && !bucketName.equals(minioConfig.getBucketName())) {
                return null;
            }
            log.info("检测到MinIO URL，直接通过SDK下载: bucket={}, object={}", bucketName, objectName);
            return downloadBytes(bucketName, objectName);
        } catch (Exception e) {
            log.warn("MinIO URL直接下载失败，将回退到HTTP下载: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 从 URL 下载并上传到 MinIO
     */
    public String uploadFromUrl(String url, String fileExtension) {
        try {
            java.net.URL downloadUrl = new java.net.URL(url);
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) downloadUrl.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            if (responseCode != 200) {
                throw new RuntimeException("下载失败，HTTP 响应码：" + responseCode);
            }
            
            byte[] data = connection.getInputStream().readAllBytes();
            connection.disconnect();
            
            String bucketName = "video".equals(fileExtension) ? minioConfig.getVideoBucket() : minioConfig.getImageBucket();
            initBucket(bucketName);

            String ext = (fileExtension != null && !fileExtension.isEmpty()) ? fileExtension : "png";
            String objectName = UUID.randomUUID().toString() + "." + ext;

            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .stream(new ByteArrayInputStream(data), data.length, -1)
                    .contentType("video".equals(ext) ? "video/mp4" : "image/" + ext)
                    .build());

            log.info("URL 上传成功：object={}, size={}bytes", objectName, data.length);
            return "video".equals(ext) ? getVideoUrl(objectName) : getImageUrl(objectName);
        } catch (Exception e) {
            log.error("URL 上传失败：{}", e.getMessage());
            throw new RuntimeException("URL 上传失败", e);
        }
    }
}
