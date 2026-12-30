package com.xixi.manjuagent.mapper;

import com.xixi.manjuagent.entity.MaterialRelation;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface MaterialRelationMapper {

    @Insert("INSERT INTO material_relations (source_material_id, target_material_id, relation_type, weight) " +
            "VALUES (#{sourceMaterialId}, #{targetMaterialId}, #{relationType}, #{weight})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(MaterialRelation relation);

    @Select("SELECT * FROM material_relations WHERE source_material_id = #{materialId} ORDER BY weight DESC")
    List<MaterialRelation> findBySource(Long materialId);

    @Select("SELECT * FROM material_relations WHERE target_material_id = #{materialId}")
    List<MaterialRelation> findByTarget(Long materialId);

    @Delete("DELETE FROM material_relations WHERE source_material_id = #{sourceId} AND target_material_id = #{targetId}")
    void delete(Long sourceId, Long targetId);

    @Delete("DELETE FROM material_relations WHERE source_material_id = #{materialId}")
    void deleteBySource(Long materialId);

    @Select("SELECT COUNT(*) FROM material_relations WHERE source_material_id = #{materialId}")
    int countBySource(Long materialId);

    @Select("SELECT * FROM material_relations WHERE source_material_id = #{sourceId} AND target_material_id = #{targetId}")
    List<MaterialRelation> findBySourceAndTarget(Long sourceId, Long targetId);

    @Select("SELECT * FROM material_relations WHERE id = #{id}")
    MaterialRelation selectById(Long id);

    @Update("UPDATE material_relations SET relation_type = #{relationType}, weight = #{weight} WHERE id = #{id}")
    void update(MaterialRelation relation);
}