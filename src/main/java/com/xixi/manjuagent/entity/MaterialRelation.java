package com.xixi.manjuagent.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialRelation {
    private Long id;
    private Long sourceMaterialId;
    private Long targetMaterialId;
    private String relationType;
    private Integer weight;
    private LocalDateTime createdAt;
}