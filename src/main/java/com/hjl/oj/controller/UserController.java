package com.hjl.oj.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.DeleteRequest;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.user.*;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.enums.MessagePermissionEnum;
import com.hjl.oj.model.enums.UserRoleEnum;
import com.hjl.oj.model.vo.AdminUserVO;
import com.hjl.oj.model.vo.CompareQuestionVO;
import com.hjl.oj.model.vo.LoginUserVO;
import com.hjl.oj.model.vo.UserCardVO;
import com.hjl.oj.model.vo.UserHomeVO;
import com.hjl.oj.model.vo.UserRoleVO;
import com.hjl.oj.model.vo.UserVO;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.ImageService;
import com.hjl.oj.service.UserHomeService;
import com.hjl.oj.service.UserImageLimitService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;

import static com.hjl.oj.service.impl.UserServiceImpl.SALT;

/**
 * 用户接口
 */
@RestController
@RequestMapping("/user")
@Slf4j
public class UserController {

    @Resource
    private UserService userService;

    @Resource
    private ImageService imageService;

    @Resource
    private ImageRefService imageRefService;

    @Resource
    private UserImageLimitService userImageLimitService;

    @Resource
    private FriendService friendService;

    @Resource
    private UserHomeService userHomeService;

    // region 登录相关

    /**
     * 用户注册
     */
    @PostMapping("/register")
    public BaseResponse<Long> userRegister(@RequestBody UserRegisterRequest userRegisterRequest) {
        if (userRegisterRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        String userName = userRegisterRequest.getUserName();
        String userAccount = userRegisterRequest.getUserAccount();
        String userPassword = userRegisterRequest.getUserPassword();
        String checkPassword = userRegisterRequest.getCheckPassword();
        if (StringUtils.isAnyBlank(userName, userAccount, userPassword, checkPassword)) {
            return null;
        }
        long result = userService.userRegister(userAccount, userPassword, checkPassword, userName);
        return ResultUtils.success(result);
    }

    /**
     * 用户登录
     */
    @PostMapping("/login")
    public BaseResponse<LoginUserVO> userLogin(@RequestBody UserLoginRequest userLoginRequest, HttpServletRequest request) {
        if (userLoginRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        String userAccount = userLoginRequest.getUserAccount();
        String userPassword = userLoginRequest.getUserPassword();
        if (StringUtils.isAnyBlank(userAccount, userPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        LoginUserVO loginUserVO = userService.userLogin(userAccount, userPassword, request);
        return ResultUtils.success(loginUserVO);
    }

    /**
     * 用户注销
     */
    @PostMapping("/logout")
    public BaseResponse<Boolean> userLogout(HttpServletRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        boolean result = userService.userLogout(request);
        return ResultUtils.success(result);
    }

    /**
     * 获取当前登录用户
     */
    @GetMapping("/get/login")
    public BaseResponse<LoginUserVO> getLoginUser(HttpServletRequest request) {
        User user = userService.getLoginUser(request);
        return ResultUtils.success(userService.getLoginUserVO(user));
    }

    // endregion

    // region 增删改查

    /**
     * 创建用户
     */
    @PostMapping("/add")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Long> addUser(@RequestBody UserAddRequest userAddRequest, HttpServletRequest request) {
        if (userAddRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = new User();
        BeanUtils.copyProperties(userAddRequest, user);
        String userRole = userAddRequest.getUserRole();
        if (StringUtils.isBlank(userRole)) {
            userRole = UserConstant.DEFAULT_ROLE;
        }
        validateUserRole(userRole);
        user.setUserRole(userRole);
        // 新用户还没传过图，只能用预设头像
        user.setUserAvatar(imageService.checkAvatar(userAddRequest.getUserAvatar(), null));
        // 默认密码 12345678
        String defaultPassword = "12345678";
        String encryptPassword = DigestUtils.md5DigestAsHex((SALT + defaultPassword).getBytes());
        user.setUserPassword(encryptPassword);
        // 账号、昵称不能为空
        String userAccount = user.getUserAccount();
        String userName = user.getUserName();
        if (StringUtils.isAnyBlank(userAccount, userName)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        // 账号不能重复
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("userAccount", userAccount);
        long count = userService.count(queryWrapper);
        if (count > 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "新增用户账号重复");
        }
        boolean result = userService.save(user);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        return ResultUtils.success(user.getId());
    }

    /**
     * 删除用户
     */
    @PostMapping("/delete")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> deleteUser(@RequestBody DeleteRequest deleteRequest, HttpServletRequest request) {
        if (deleteRequest == null || deleteRequest.getId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        if (loginUser.getId().equals(deleteRequest.getId())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "不能删除当前登录用户");
        }
        boolean b = userService.removeById(deleteRequest.getId());
        // 这个用户传的头像没人用了，过几天被清理；单独设的图片限额也不要了
        imageRefService.clearRefs(ImagePurposeEnum.AVATAR, deleteRequest.getId());
        userImageLimitService.removeLimit(deleteRequest.getId());
        // 好友、申请、黑名单和他那边的会话（别人的会话和消息留着，显示「已注销」）
        friendService.removeUser(deleteRequest.getId());
        return ResultUtils.success(b);
    }

    /**
     * 更新用户
     */
    @PostMapping("/update")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> updateUser(@RequestBody UserUpdateRequest userUpdateRequest,
                                            HttpServletRequest request) {
        if (userUpdateRequest == null || userUpdateRequest.getId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = new User();
        BeanUtils.copyProperties(userUpdateRequest, user);
        if (userUpdateRequest.getUserRole() != null) {
            validateUserRole(userUpdateRequest.getUserRole());
        }
        User loginUser = userService.getLoginUser(request);
        if (loginUser.getId().equals(userUpdateRequest.getId())
                && userUpdateRequest.getUserRole() != null
                && !UserConstant.ADMIN_ROLE.equals(userUpdateRequest.getUserRole())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "不能降级或封禁当前登录管理员");
        }
        // 管理员只能保留这个用户自己传的头像，或换成预设头像
        user.setUserAvatar(imageService.checkAvatar(userUpdateRequest.getUserAvatar(), user.getId()));
        boolean result = userService.updateById(user);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        syncAvatarRef(user);
        return ResultUtils.success(true);
    }

    /**
     * 根据 id 获取用户（仅管理员）
     */
    @GetMapping("/get")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<AdminUserVO> getUserById(long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = userService.getById(id);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR);
        return ResultUtils.success(AdminUserVO.objToVo(user));
    }

    /**
     * 根据 id 获取包装类
     */
    @GetMapping("/get/vo")
    public BaseResponse<UserVO> getUserVOById(long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = userService.getById(id);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR);
        return ResultUtils.success(userService.getUserVO(user));
    }

    /**
     * 用户卡片：点头像、名字时弹出，带通过题数和与我的关系（不含账号）
     */
    @GetMapping("/card")
    public BaseResponse<UserCardVO> getUserCard(@RequestParam long id, HttpServletRequest request) {
        ThrowUtils.throwIf(id <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(friendService.getCard(id, userService.getLoginUser(request)));
    }

    /**
     * 个人主页：资料和关系、做题记录（他关了只给自己看）、出的题数、和我比的三个数
     */
    @GetMapping("/home")
    public BaseResponse<UserHomeVO> getUserHome(@RequestParam long id, HttpServletRequest request) {
        ThrowUtils.throwIf(id <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(userHomeService.getHome(id, userService.getLoginUser(request)));
    }

    /**
     * 和我比：kind 为 both 都通过 / theirs 他过了我还没过 / mine 我过了他还没过；从易到难
     */
    @GetMapping("/home/compare")
    public BaseResponse<Page<CompareQuestionVO>> compareUserSolved(@RequestParam long id, @RequestParam String kind,
                                                                   @RequestParam(defaultValue = "1") long current,
                                                                   @RequestParam(defaultValue = "20") long pageSize,
                                                                   HttpServletRequest request) {
        ThrowUtils.throwIf(id <= 0, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(userHomeService.compare(id, kind, current, pageSize,
                userService.getLoginUser(request)));
    }

    /**
     * 分页获取用户列表（仅管理员）
     */
    @PostMapping("/list/page")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<AdminUserVO>> listUserByPage(@RequestBody UserQueryRequest userQueryRequest,
                                                          HttpServletRequest request) {
        if (userQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        long current = userQueryRequest.getCurrent();
        long size = userQueryRequest.getPageSize();
        Page<User> userPage = userService.page(new Page<>(current, size),
                userService.getQueryWrapper(userQueryRequest));
        Page<AdminUserVO> adminUserVOPage = new Page<>(current, size, userPage.getTotal());
        adminUserVOPage.setRecords(userPage.getRecords().stream()
                .map(AdminUserVO::objToVo)
                .toList());
        return ResultUtils.success(adminUserVOPage);
    }

    /**
     * 分页获取用户封装列表
     */
    @PostMapping("/list/page/vo")
    public BaseResponse<Page<UserVO>> listUserVOByPage(@RequestBody UserQueryRequest userQueryRequest,
                                                       HttpServletRequest request) {
        if (userQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        long current = userQueryRequest.getCurrent();
        long size = userQueryRequest.getPageSize();
        // 限制爬虫
        ThrowUtils.throwIf(size > 20, ErrorCode.PARAMS_ERROR);
        // 要登录；不能按账号和第三方 id 找人（账号不公开，免得被一个个试出来；按账号找人用 /friend/search）
        userService.getLoginUser(request);
        userQueryRequest.setUserAccount(null);
        userQueryRequest.setUnionId(null);
        userQueryRequest.setMpOpenId(null);
        Page<User> userPage = userService.page(new Page<>(current, size),
                userService.getQueryWrapper(userQueryRequest));
        Page<UserVO> userVOPage = new Page<>(current, size, userPage.getTotal());
        List<UserVO> userVO = userService.getUserVO(userPage.getRecords());
        userVOPage.setRecords(userVO);
        return ResultUtils.success(userVOPage);
    }

    // endregion

    /**
     * 更新个人信息
     */
    @PostMapping("/update/my")
    public BaseResponse<Boolean> updateMyUser(@RequestBody UserUpdateMyRequest userUpdateMyRequest,
                                              HttpServletRequest request) {
        if (userUpdateMyRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        String permission = userUpdateMyRequest.getMessagePermission();
        ThrowUtils.throwIf(permission != null && !MessagePermissionEnum.isValid(permission), ErrorCode.PARAMS_ERROR,
                "消息设置无效");
        User user = new User();
        BeanUtils.copyProperties(userUpdateMyRequest, user);
        user.setId(loginUser.getId());
        if (userUpdateMyRequest.getShowSolved() != null) {
            user.setShowSolved(userUpdateMyRequest.getShowSolved() ? 1 : 0);
        }
        user.setUserAvatar(imageService.checkAvatar(userUpdateMyRequest.getUserAvatar(), user.getId()));
        boolean result = userService.updateById(user);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        syncAvatarRef(user);
        return ResultUtils.success(true);
    }

    /**
     * 头像改了：记下现在用的是哪张传上来的图，换下来的那张没人用了，过几天被清理
     */
    private void syncAvatarRef(User user) {
        if (user.getUserAvatar() != null) {
            imageRefService.syncRefs(ImagePurposeEnum.AVATAR, user.getId(), user.getUserAvatar());
        }
    }

    /**
     * 获取用户角色选项（仅管理员）。
     */
    @GetMapping("/supported-roles")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<List<UserRoleVO>> getSupportedRoles() {
        List<UserRoleVO> roles = Arrays.stream(UserRoleEnum.values())
                .map(role -> new UserRoleVO(role.getText(), role.getValue()))
                .toList();
        return ResultUtils.success(roles);
    }

    /**
     * 修改个人密码。
     */
    @PostMapping("/update/password")
    public BaseResponse<Boolean> updateMyPassword(@RequestBody UserPasswordUpdateRequest passwordRequest,
                                                  HttpServletRequest request) {
        if (passwordRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        boolean result = userService.updateMyPassword(loginUser,
                passwordRequest.getOldPassword(),
                passwordRequest.getNewPassword(),
                passwordRequest.getCheckPassword());
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        return ResultUtils.success(true);
    }

    private void validateUserRole(String userRole) {
        if (UserRoleEnum.getEnumByValue(userRole) == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户角色错误");
        }
    }
}
