package com.xixi.manjuagent.library;

import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.mapper.MaterialMapper;
import com.xixi.manjuagent.security.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class LibraryMaterialService {

    private final MaterialMapper materialMapper;

    public LibraryMaterialService(MaterialMapper materialMapper) {
        this.materialMapper = materialMapper;
        initializeDefaultMaterials();
    }

    private void initializeDefaultMaterials() {
        // 获取当前用户ID，如果没有则使用系统用户ID 1
        Long userId = getCurrentUserId();
        
        // 确保userId不为null
        if (userId == null) {
            userId = 1L;
        }
        
        // 检查是否已有素材
        List<Material> existingMaterials = materialMapper.selectByUserId(userId);
        if (existingMaterials.isEmpty()) {
            log.info("初始化默认素材库... userId={}", userId);

            Material sakura = Material.builder()
                    .userId(userId)
                    .name("樱花少女")
                    .type("image")
                    .uuid(UUID.randomUUID().toString())
                    .originalFilename("sakura-girl.png")
                    .url("https://images.unsplash.com/photo-1544005313-94ddf0286df2?w=400")
                    .thumbnailUrl("https://images.unsplash.com/photo-1544005313-94ddf0286df2?w=200")
                    .tags("少女,樱花,校园,角色")
                    .description("粉色头发的可爱少女角色，适合校园题材")
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .build();

            Material cyberpunk = Material.builder()
                    .userId(userId)
                    .name("赛博朋克战士")
                    .type("image")
                    .uuid(UUID.randomUUID().toString())
                    .originalFilename("cyberpunk-warrior.png")
                    .url("https://images.unsplash.com/photo-1535295972055-1c762f4483e5?w=400")
                    .thumbnailUrl("https://images.unsplash.com/photo-1535295972055-1c762f4483e5?w=200")
                    .tags("赛博朋克,战士,科幻,角色")
                    .description("未来风格的机械战士，适合科幻题材")
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .build();

            materialMapper.insert(sakura);
            materialMapper.insert(cyberpunk);
            log.info("默认素材库初始化完成");
        }
    }

    private Long getCurrentUserId() {
        try {
            Long userId = SecurityUtils.getCurrentUserId();
            return userId != null ? userId : 1L;
        } catch (Exception e) {
            // 如果没有登录用户，返回系统用户ID 1
            return 1L;
        }
    }

    public List<Material> getAllMaterials() {
        return materialMapper.selectByUserId(getCurrentUserId());
    }

    public Optional<Material> getMaterialById(Long id) {
        return Optional.ofNullable(materialMapper.selectById(id));
    }

    public List<Material> getMaterialsByType(String type) {
        return materialMapper.selectByUserIdAndType(getCurrentUserId(), type);
    }

    public List<Material> searchMaterials(String keyword) {
        return materialMapper.searchByKeyword(getCurrentUserId(), keyword);
    }

    public Material saveMaterial(Material material) {
        if (material.getId() == null) {
            material.setUserId(getCurrentUserId());
            material.setUuid(UUID.randomUUID().toString());
            material.setCreatedAt(LocalDateTime.now());
            material.setUpdatedAt(LocalDateTime.now());
            materialMapper.insert(material);
        } else {
            material.setUpdatedAt(LocalDateTime.now());
            materialMapper.update(material);
        }
        return material;
    }

    public void deleteMaterial(Long id) {
        materialMapper.deleteById(id);
    }

    public long count() {
        return getAllMaterials().size();
    }

    public List<Material> getMaterialsByGroupId(Long groupId) {
        return materialMapper.selectByGroupId(groupId);
    }
}
