package com.xixi.manjuagent.controller;

import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.service.MaterialRelationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/materials/relations")
@Slf4j
public class MaterialRelationController {

    private final MaterialRelationService relationService;

    public MaterialRelationController(MaterialRelationService relationService) {
        this.relationService = relationService;
    }

    @PostMapping
    public ResponseEntity<Void> createRelation(@RequestBody Map<String, Object> request) {
        Long sourceId = ((Number) request.get("sourceMaterialId")).longValue();
        Long targetId = ((Number) request.get("targetMaterialId")).longValue();

        if (sourceId == null || targetId == null) {
            return ResponseEntity.badRequest().build();
        }

        relationService.createRelation(sourceId, targetId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/batch")
    public ResponseEntity<Void> createRelations(@RequestBody Map<String, Object> request) {
        Long sourceId = ((Number) request.get("sourceMaterialId")).longValue();
        @SuppressWarnings("unchecked")
        List<Number> targetIds = (List<Number>) request.get("targetMaterialIds");

        if (sourceId == null || targetIds == null || targetIds.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        List<Long> targetIdList = targetIds.stream()
                .map(Number::longValue)
                .collect(java.util.stream.Collectors.toList());

        relationService.createRelations(sourceId, targetIdList);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteRelation(@RequestBody Map<String, Object> request) {
        Long sourceId = ((Number) request.get("sourceMaterialId")).longValue();
        Long targetId = ((Number) request.get("targetMaterialId")).longValue();

        if (sourceId == null || targetId == null) {
            return ResponseEntity.badRequest().build();
        }

        relationService.deleteRelation(sourceId, targetId);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{materialId}")
    public ResponseEntity<Void> deleteAllRelations(@PathVariable Long materialId) {
        relationService.deleteAllRelations(materialId);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/{materialId}/references")
    public ResponseEntity<List<Material>> getReferences(@PathVariable Long materialId) {
        List<Material> references = relationService.getReferenceMaterials(materialId);
        return ResponseEntity.ok(references);
    }

    @GetMapping("/{materialId}/reference-urls")
    public ResponseEntity<List<String>> getReferenceUrls(@PathVariable Long materialId) {
        List<String> urls = relationService.getReferenceImageUrls(materialId);
        return ResponseEntity.ok(urls);
    }

    @GetMapping("/{materialId}/count")
    public ResponseEntity<Map<String, Integer>> getRelationCount(@PathVariable Long materialId) {
        int count = relationService.getRelationCount(materialId);
        return ResponseEntity.ok(Map.of("count", count));
    }

    @GetMapping("/{materialId}/connected-from")
    public ResponseEntity<List<Material>> getConnectedFrom(@PathVariable Long materialId) {
        List<Material> materials = relationService.getConnectedFrom(materialId);
        return ResponseEntity.ok(materials);
    }
}