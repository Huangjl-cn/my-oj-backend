package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试里读 MyBatis-Plus 条件构造器：where 里的「列 = 值」和 update 的「set 列 = 值」
 */
final class WrapperConditions {

    private static final Pattern EQUALS =
            Pattern.compile("(\\w+)\\s*=\\s*#\\{ew\\.paramNameValuePairs\\.(MPGENVAL\\d+)}");

    private WrapperConditions() {
    }

    /**
     * where 里所有「列 = 值」（不含 &lt;&gt;、IN 等）
     */
    static Map<String, Object> eqs(Wrapper<?> wrapper) {
        AbstractWrapper<?, ?, ?> abstractWrapper = (AbstractWrapper<?, ?, ?>) wrapper;
        return read(abstractWrapper.getSqlSegment(), abstractWrapper.getParamNameValuePairs());
    }

    /**
     * update 里所有 set 的列和值
     */
    static Map<String, Object> sets(Wrapper<?> wrapper) {
        UpdateWrapper<?> updateWrapper = (UpdateWrapper<?>) wrapper;
        return read(updateWrapper.getSqlSet(), updateWrapper.getParamNameValuePairs());
    }

    private static Map<String, Object> read(String sql, Map<String, Object> params) {
        Map<String, Object> result = new HashMap<>();
        if (sql == null) {
            return result;
        }
        Matcher matcher = EQUALS.matcher(sql);
        while (matcher.find()) {
            result.put(matcher.group(1), params.get(matcher.group(2)));
        }
        return result;
    }
}
