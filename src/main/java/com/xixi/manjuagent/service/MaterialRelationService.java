package com.xixi.manjuagent.service;

import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.entity.MaterialRelation;
import com.xixi.manjuagent.mapper.MaterialMapper;
import com.xixi.manjuagent.mapper.MaterialRelationMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Slf4j
public class MaterialRelationService {

    private final MaterialRelationMapper relationMapper;
    private final MaterialMapper materialMapper;

    public MaterialRelationService(MaterialRelationMapper relationMapper, MaterialMapper materialMapper) {
        this.relationMapper = relationMapper;
        this.materialMapper = materialMapper;
    }

    public void createRelation(Long sourceMaterialId, Long targetMaterialId) {
        createRelation(sourceMaterialId, targetMaterialId, "reference", 1);
    }

    public void createRelation(Long sourceMaterialId, Long targetMaterialId, String relationType, int weight) {
        MaterialRelation relation = new MaterialRelation();
        relation.setSourceMaterialId(sourceMaterialId);
        relation.setTargetMaterialId(targetMaterialId);
        relation.setRelationType(relationType);
        relation.setWeight(weight);
        relationMapper.insert(relation);
        log.info("创建素材连线: {} -> {} (类型: {}, 权重: {})", sourceMaterialId, targetMaterialId, relationType, weight);
    }

    public void deleteRelation(Long sourceId, Long targetId) {
        relationMapper.delete(sourceId, targetId);
        log.info("删除素材连线: {} -> {}", sourceId, targetId);
    }

    public void deleteAllRelations(Long sourceMaterialId) {
        relationMapper.deleteBySource(sourceMaterialId);
        log.info("删除素材所有连线: {}", sourceMaterialId);
    }

    public List<Material> getReferenceMaterials(Long sourceMaterialId) {
        List<MaterialRelation> relations = relationMapper.findBySource(sourceMaterialId);
        if (relations.isEmpty()) {
            log.info("素材 {} 没有连接到任何参考素材", sourceMaterialId);
            return new ArrayList<>();
        }

        log.info("素材 {} 有 {} 条连线", sourceMaterialId, relations.size());

        List<Long> targetIds = relations.stream()
                .map(MaterialRelation::getTargetMaterialId)
                .collect(Collectors.toList());

        List<Material> references = new ArrayList<>();
        for (Long targetId : targetIds) {
            Material material = materialMapper.selectById(targetId);
            if (material != null) {
                references.add(material);
            }
        }

        return references;
    }

    public List<String> getReferenceImageUrls(Long sourceMaterialId) {
        List<Material> references = getReferenceMaterials(sourceMaterialId);
        List<String> urls = references.stream()
                .map(Material::getUrl)
                .filter(url -> url != null && !url.isEmpty())
                .collect(Collectors.toList());

        log.info("素材 {} 获取到 {} 个参考图片URL", sourceMaterialId, urls.size());
        return urls;
    }

    public List<Material> getConnectedFrom(Long targetMaterialId) {
        List<MaterialRelation> relations = relationMapper.findByTarget(targetMaterialId);
        if (relations.isEmpty()) {
            return new ArrayList<>();
        }

        List<Long> sourceIds = relations.stream()
                .map(MaterialRelation::getSourceMaterialId)
                .collect(Collectors.toList());

        return sourceIds.stream()
                .map(materialMapper::selectById)
                .filter(m -> m != null)
                .collect(Collectors.toList());
    }

    public int getRelationCount(Long sourceMaterialId) {
        return relationMapper.countBySource(sourceMaterialId);
    }

    public void createRelations(Long sourceMaterialId, List<Long> targetMaterialIds) {
        for (Long targetId : targetMaterialIds) {
            try {
                createRelation(sourceMaterialId, targetId);
            } catch (Exception e) {
                log.warn("创建连线失败: {} -> {} : {}", sourceMaterialId, targetId, e.getMessage());
            }
        }
        log.info("批量创建连线完成: {} -> {} 个目标", sourceMaterialId, targetMaterialIds.size());
    }
}