package com.hjl.oj.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.user.UserQueryRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.LoginUserVO;
import com.hjl.oj.model.vo.UserVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 用户服务
 */
public interface UserService extends IService<User> {

    /**
     * 获取当前登录用户（每次从库里重新取）。密码在别处改过（重置、改密码）的会话算失效：清掉登录态、当作没登录
     */
    User getLoginUser(HttpServletRequest request);

    /**
     * 获取当前登录用户，没登录（或账号被封禁）时返回 null，用于登录不登录都能访问的接口
     */
    default User getLoginUserPermitNull(HttpServletRequest request) {
        try {
            return getLoginUser(request);
        } catch (BusinessException e) {
            return null;
        }
    }

    /**
     * 是否为管理员
     */
    boolean isAdmin(HttpServletRequest request);

    /**
     * 是否为管理员
     */
    boolean isAdmin(User user);

    /**
     * 用户注销
     */
    boolean userLogout(HttpServletRequest request);

    /**
     * 获取脱敏的已登录用户信息
     */
    LoginUserVO getLoginUserVO(User user);

    /**
     * 获取脱敏的用户信息
     */
    UserVO getUserVO(User user);

    /**
     * 获取脱敏的用户信息
     */
    List<UserVO> getUserVO(List<User> userList);

    /**
     * 获取查询条件
     */
    QueryWrapper<User> getQueryWrapper(UserQueryRequest userQueryRequest);

}
