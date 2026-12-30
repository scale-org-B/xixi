package com.xixi.manjuagent.controller;

import com.xixi.manjuagent.entity.Material;
import com.xixi.manjuagent.service.MaterialReferenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 素材引用控制器
 * 支持通过@方式引用连接的图片/视频
 */
@RestController
@RequestMapping("/api/materials/references")
@RequiredArgsConstructor
@Slf4j
public class MaterialReferenceController {

    private final MaterialReferenceService referenceService;

    /**
     * 获取用户所有可引用的素材（图片和视频）
     * 用于@引用时的选择框
     */
    @GetMapping("/selectable")
    public ResponseEntity<Map<String, Object>> getSelectableMaterials(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Long excludeId) {
        
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        List<Material> materials;
        if (type != null && !type.isEmpty()) {
            materials = referenceService.getReferenceableMaterialsByType(userId, type);
        } else {
            materials = referenceService.getReferenceableMaterials(userId);
        }

        // 排除指定的素材（比如生成框自己）
        if (excludeId != null) {
            materials = materials.stream()
                    .filter(m -> !m.getId().equals(excludeId))
                    .collect(Collectors.toList());
        }

        Map<String, Object> response = new HashMap<>();
        response.put("materials", materials);
        response.put("total", materials.size());
        
        log.info("获取可引用素材列表: userId={}, type={}, excludeId={}, 数量={}", 
                userId, type, excludeId, materials.size());
        
        return ResponseEntity.ok(response);
    }

    /**
     * 创建引用关系（@引用）
     * @param request { sourceMaterialId, targetMaterialId, elementName }
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> createReference(@RequestBody Map<String, Object> request) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        Long sourceId = getLongFromMap(request, "sourceMaterialId");
        Long targetId = getLongFromMap(request, "targetMaterialId");
        String elementName = (String) request.get("elementName");

        if (sourceId == null || targetId == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "源素材ID和目标素材ID不能为空"));
        }

        referenceService.createReference(sourceId, targetId, elementName);

        return ResponseEntity.ok(Map.of(
                "message", "引用创建成功",
                "sourceMaterialId", sourceId,
                "targetMaterialId", targetId,
                "elementName", elementName
        ));
    }

    /**
     * 批量创建引用关系
     * @param request { sourceMaterialId, targetMaterialIds, elementName }
     */
    @PostMapping("/batch")
    public ResponseEntity<Map<String, Object>> createReferences(@RequestBody Map<String, Object> request) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        Long sourceId = getLongFromMap(request, "sourceMaterialId");
        List<Number> targetIdNumbers = (List<Number>) request.get("targetMaterialIds");
        String elementName = (String) request.get("elementName");

        if (sourceId == null || targetIdNumbers == null || targetIdNumbers.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "源素材ID和目标素材ID列表不能为空"));
        }

        List<Long> targetIds = targetIdNumbers.stream()
                .map(Number::longValue)
                .collect(Collectors.toList());

        referenceService.createReferences(sourceId, targetIds, elementName);

        return ResponseEntity.ok(Map.of(
                "message", "批量引用创建成功",
                "sourceMaterialId", sourceId,
                "count", targetIds.size()
        ));
    }

    /**
     * 获取某个素材的所有引用详情
     * @param materialId 素材ID
     */
    @GetMapping("/{materialId}")
    public ResponseEntity<Map<String, Object>> getReferences(@PathVariable Long materialId) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        List<MaterialReferenceService.ReferenceDetail> details = referenceService.getReferenceDetails(materialId);
        
        Map<String, Object> response = new HashMap<>();
        response.put("references", details);
        response.put("total", details.size());
        
        return ResponseEntity.ok(response);
    }

    /**
     * 获取引用某个素材的所有源素材（反向引用）
     * @param materialId 素材ID
     */
    @GetMapping("/{materialId}/referenced-by")
    public ResponseEntity<Map<String, Object>> getReferencedBy(@PathVariable Long materialId) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        List<Material> materials = referenceService.getReferencedBy(materialId);
        
        Map<String, Object> response = new HashMap<>();
        response.put("materials", materials);
        response.put("total", materials.size());
        
        return ResponseEntity.ok(response);
    }

    /**
     * 更新引用的元素名称
     * @param relationId 关系ID
     * @param request { elementName }
     */
    @PutMapping("/{relationId}/element-name")
    public ResponseEntity<Map<String, Object>> updateElementName(
            @PathVariable Long relationId,
            @RequestBody Map<String, String> request) {
        
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        String elementName = request.get("elementName");
        if (elementName == null || elementName.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "元素名称不能为空"));
        }

        referenceService.updateReferenceElement(relationId, elementName.trim());

        return ResponseEntity.ok(Map.of(
                "message", "元素名称更新成功",
                "relationId", relationId,
                "elementName", elementName.trim()
        ));
    }

    /**
     * 删除单个引用关系
     * @param request { sourceMaterialId, targetMaterialId }
     */
    @DeleteMapping
    public ResponseEntity<Map<String, Object>> deleteReference(@RequestBody Map<String, Object> request) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        Long sourceId = getLongFromMap(request, "sourceMaterialId");
        Long targetId = getLongFromMap(request, "targetMaterialId");

        if (sourceId == null || targetId == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "源素材ID和目标素材ID不能为空"));
        }

        referenceService.deleteReference(sourceId, targetId);

        return ResponseEntity.ok(Map.of("message", "引用删除成功"));
    }

    /**
     * 删除某个素材的所有引用
     * @param materialId 素材ID
     */
    @DeleteMapping("/{materialId}")
    public ResponseEntity<Map<String, Object>> deleteAllReferences(@PathVariable Long materialId) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        referenceService.deleteAllReferences(materialId);

        return ResponseEntity.ok(Map.of("message", "所有引用已删除"));
    }

    /**
     * 检查是否存在引用关系
     */
    @GetMapping("/exists")
    public ResponseEntity<Map<String, Object>> checkReferenceExists(
            @RequestParam Long sourceMaterialId,
            @RequestParam Long targetMaterialId) {
        
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        boolean exists = referenceService.hasReference(sourceMaterialId, targetMaterialId);

        return ResponseEntity.ok(Map.of("exists", exists));
    }

    /**
     * 获取引用数量
     */
    @GetMapping("/{materialId}/count")
    public ResponseEntity<Map<String, Object>> getReferenceCount(@PathVariable Long materialId) {
        Long userId = getCurrentUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("error", "未认证"));
        }

        int count = referenceService.getReferenceCount(materialId);

        return ResponseEntity.ok(Map.of("count", count));
    }

    private Long getCurrentUserId() {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.isAuthenticated()) {
                return (Long) authentication.getPrincipal();
            }
        } catch (Exception e) {
            log.warn("无法获取当前用户ID: {}", e.getMessage());
        }
        return null;
    }

    private Long getLongFromMap(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return null;
    }
}