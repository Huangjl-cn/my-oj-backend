package com.hjl.oj.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.CompareQuestionVO;
import com.hjl.oj.model.vo.UserHomeVO;

/**
 * 个人主页（要登录）。规则见 AGENTS.md「个人主页」
 */
public interface UserHomeService {

    /**
     * 「和我比」的三组：都通过了 / 他过了我还没过 / 我过了他还没过
     */
    String BOTH = "both";

    String THEIRS = "theirs";

    String MINE = "mine";

    UserHomeVO getHome(long userId, User viewer);

    /**
     * 「和我比」的一组题：按难度从易到难，同难度按题号
     */
    Page<CompareQuestionVO> compare(long userId, String kind, long current, long pageSize, User viewer);
}
