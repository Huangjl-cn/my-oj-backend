package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hjl.oj.model.entity.QuestionListItem;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

public interface QuestionListItemMapper extends BaseMapper<QuestionListItem> {

    /**
     * 几个题单里的题，按题单、顺序排好。已删除的题不算；没通过审核的题只有出题人自己看得到
     *
     * @param viewerId 当前用户
     */
    List<QuestionListItem> selectActiveItems(@Param("listIds") Collection<Long> listIds,
                                             @Param("viewerId") long viewerId);
}
