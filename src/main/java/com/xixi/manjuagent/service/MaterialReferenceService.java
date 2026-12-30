package com.xixi.manjuagent.service;

import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.entity.MaterialRelation;
import com.xixi.manjuagent.mapper.MaterialMapper;
import com.xixi.manjuagent.mapper.MaterialRelationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 素材引用服务
 * 支持通过@方式引用连接的图片/视频
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MaterialReferenceService {

    private final MaterialMapper materialMapper;
    private final MaterialRelationMapper relationMapper;

    /**
     * 获取用户所有可引用的素材（图片和视频）
     * @param userId 用户ID
     * @return 素材列表
     */
    public List<Material> getReferenceableMaterials(Long userId) {
        List<Material> materials = materialMapper.selectByUserId(userId);
        log.info("获取用户可引用素材: userId={}, 数量={}", userId, materials.size());
        return materials;
    }

    /**
     * 获取用户指定类型的可引用素材
     * @param userId 用户ID
     * @param type 类型（image/video）
     * @return 素材列表
     */
    public List<Material> getReferenceableMaterialsByType(Long userId, String type) {
        List<Material> materials = materialMapper.selectByUserIdAndType(userId, type);
        log.info("获取用户可引用素材: userId={}, type={}, 数量={}", userId, type, materials.size());
        return materials;
    }

    /**
     * 创建引用关系（@引用）
     * @param sourceMaterialId 源素材ID（生成框）
     * @param targetMaterialId 目标素材ID（被引用的图片/视频）
     * @param elementName 元素名称（告诉生成框这个元素是什么）
     */
    public void createReference(Long sourceMaterialId, Long targetMaterialId, String elementName) {
        // 检查是否已存在相同的引用关系
        List<MaterialRelation> existing = relationMapper.findBySourceAndTarget(sourceMaterialId, targetMaterialId);
        if (!existing.isEmpty()) {
            log.warn("引用关系已存在: {} -> {}", sourceMaterialId, targetMaterialId);
            return;
        }

        MaterialRelation relation = new MaterialRelation();
        relation.setSourceMaterialId(sourceMaterialId);
        relation.setTargetMaterialId(targetMaterialId);
        relation.setRelationType(elementName != null ? elementName : "reference");
        relation.setWeight(1);
        relation.setCreatedAt(LocalDateTime.now());
        
        relationMapper.insert(relation);
        log.info("创建素材引用: {} @-> {} (元素: {})", sourceMaterialId, targetMaterialId, elementName);
    }

    /**
     * 批量创建引用关系
     * @param sourceMaterialId 源素材ID
     * @param targetMaterialIds 目标素材ID列表
     * @param elementName 元素名称
     */
    public void createReferences(Long sourceMaterialId, List<Long> targetMaterialIds, String elementName) {
        for (Long targetId : targetMaterialIds) {
            try {
                createReference(sourceMaterialId, targetId, elementName);
            } catch (Exception e) {
                log.warn("创建引用失败: {} -> {} : {}", sourceMaterialId, targetId, e.getMessage());
            }
        }
        log.info("批量创建引用完成: {} @-> {} 个目标", sourceMaterialId, targetMaterialIds.size());
    }

    /**
     * 获取某个素材的所有引用（被@的素材）
     * @param sourceMaterialId 源素材ID
     * @return 被引用的素材列表
     */
    public List<Material> getReferences(Long sourceMaterialId) {
        List<MaterialRelation> relations = relationMapper.findBySource(sourceMaterialId);
        if (relations.isEmpty()) {
            log.info("素材 {} 没有引用任何素材", sourceMaterialId);
            return new ArrayList<>();
        }

        log.info("素材 {} 有 {} 个引用", sourceMaterialId, relations.size());

        List<Long> targetIds = relations.stream()
                .map(MaterialRelation::getTargetMaterialId)
                .collect(Collectors.toList());

        return targetIds.stream()
                .map(materialMapper::selectById)
                .filter(m -> m != null)
                .collect(Collectors.toList());
    }

    /**
     * 获取某个素材的所有引用详情（包含关系类型）
     * @param sourceMaterialId 源素材ID
     * @return 引用详情列表
     */
    public List<ReferenceDetail> getReferenceDetails(Long sourceMaterialId) {
        List<MaterialRelation> relations = relationMapper.findBySource(sourceMaterialId);
        
        List<ReferenceDetail> details = new ArrayList<>();
        for (MaterialRelation relation : relations) {
            Material targetMaterial = materialMapper.selectById(relation.getTargetMaterialId());
            if (targetMaterial != null) {
                details.add(new ReferenceDetail(
                        relation.getId(),
                        sourceMaterialId,
                        relation.getTargetMaterialId(),
                        targetMaterial,
                        relation.getRelationType(),
                        relation.getCreatedAt()
                ));
            }
        }
        
        log.info("素材 {} 获取引用详情: {} 条", sourceMaterialId, details.size());
        return details;
    }

    /**
     * 获取引用某个素材的所有源素材（反向引用）
     * @param targetMaterialId 目标素材ID
     * @return 引用该素材的源素材列表
     */
    public List<Material> getReferencedBy(Long targetMaterialId) {
        List<MaterialRelation> relations = relationMapper.findByTarget(targetMaterialId);
        
        List<Long> sourceIds = relations.stream()
                .map(MaterialRelation::getSourceMaterialId)
                .collect(Collectors.toList());

        return sourceIds.stream()
                .map(materialMapper::selectById)
                .filter(m -> m != null)
                .collect(Collectors.toList());
    }

    /**
     * 删除引用关系
     * @param sourceMaterialId 源素材ID
     * @param targetMaterialId 目标素材ID
     */
    public void deleteReference(Long sourceMaterialId, Long targetMaterialId) {
        relationMapper.delete(sourceMaterialId, targetMaterialId);
        log.info("删除素材引用: {} @-> {}", sourceMaterialId, targetMaterialId);
    }

    /**
     * 删除某个素材的所有引用
     * @param sourceMaterialId 源素材ID
     */
    public void deleteAllReferences(Long sourceMaterialId) {
        relationMapper.deleteBySource(sourceMaterialId);
        log.info("删除素材所有引用: {}", sourceMaterialId);
    }

    /**
     * 更新引用的元素名称
     * @param relationId 关系ID
     * @param elementName 新的元素名称
     */
    public void updateReferenceElement(Long relationId, String elementName) {
        MaterialRelation relation = relationMapper.selectById(relationId);
        if (relation != null) {
            relation.setRelationType(elementName);
            relationMapper.update(relation);
            log.info("更新引用元素名称: relationId={}, elementName={}", relationId, elementName);
        }
    }

    /**
     * 获取引用数量
     * @param sourceMaterialId 源素材ID
     * @return 引用数量
     */
    public int getReferenceCount(Long sourceMaterialId) {
        return relationMapper.countBySource(sourceMaterialId);
    }

    /**
     * 检查是否存在引用关系
     */
    public boolean hasReference(Long sourceMaterialId, Long targetMaterialId) {
        List<MaterialRelation> relations = relationMapper.findBySourceAndTarget(sourceMaterialId, targetMaterialId);
        return !relations.isEmpty();
    }

    /**
     * 引用详情内部类
     */
    @lombok.Data
    public static class ReferenceDetail {
        private Long relationId;
        private Long sourceMaterialId;
        private Long targetMaterialId;
        private Material targetMaterial;
        private String elementName;
        private LocalDateTime createdAt;

        public ReferenceDetail(Long relationId, Long sourceMaterialId, Long targetMaterialId,
                              Material targetMaterial, String elementName, LocalDateTime createdAt) {
            this.relationId = relationId;
            this.sourceMaterialId = sourceMaterialId;
            this.targetMaterialId = targetMaterialId;
            this.targetMaterial = targetMaterial;
            this.elementName = elementName;
            this.createdAt = createdAt;
        }
    }
}