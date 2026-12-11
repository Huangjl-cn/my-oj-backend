package com.hjl.oj.controller;

import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.DeleteRequest;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.image.ImageCleanupRunner;
import com.hjl.oj.image.ImageFile;
import com.hjl.oj.image.ImageKeys;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.model.dto.image.ImageDeleteRequest;
import com.hjl.oj.model.dto.image.UserImageLimitRequest;
import com.hjl.oj.model.entity.ImageCleanupRun;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ImageCleanupRunVO;
import com.hjl.oj.model.vo.ImageOverviewVO;
import com.hjl.oj.model.vo.ImageUploadVO;
import com.hjl.oj.model.vo.ImageUsageVO;
import com.hjl.oj.model.vo.UserImageLimitVO;
import com.hjl.oj.service.ImageService;
import com.hjl.oj.service.UserImageLimitService;
import com.hjl.oj.service.UserService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 图片。线上看图不经过这里：nginx 直接从 OSS 内网取，/img/check/ 下的先用 /image/auth 问一下能不能看
 */
@RestController
@RequestMapping("/image")
public class ImageController {

    private static final String RAW_PREFIX = "/image/raw/";

    @Resource
    private ImageService imageService;

    @Resource
    private UserService userService;

    @Resource
    private ImageProperties imageProperties;

    @Resource
    private ImageCleanupRunner cleanupRunner;

    @Resource
    private UserImageLimitService userImageLimitService;

    /**
     * 上传一张图（要登录）。purpose：question 题面、题解 / note 笔记 / avatar 头像 / feedback 反馈截图 / chat 聊天。
     * 返回的地址直接写进 Markdown
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BaseResponse<ImageUploadVO> upload(@RequestPart("file") MultipartFile file,
                                              @RequestParam("purpose") String purpose,
                                              HttpServletRequest request) {
        return ResultUtils.success(imageService.upload(file, purpose, userService.getLoginUser(request)));
    }

    /**
     * 我的图片空间和今天还能传几张（要登录）
     */
    @GetMapping("/usage")
    public BaseResponse<ImageUsageVO> getUsage(HttpServletRequest request) {
        return ResultUtils.success(imageService.getUsage(userService.getLoginUser(request)));
    }

    /**
     * 管理员立刻删掉一张图（比如违规的），不等清理
     */
    @PostMapping("/admin/delete")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> deleteByAdmin(@RequestBody ImageDeleteRequest deleteRequest) {
        ThrowUtils.throwIf(deleteRequest == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(imageService.deleteByAdmin(deleteRequest.getUrl()));
    }

    /**
     * 「图片管理」的概览：一共多少图、在用的、等着清理的，下次什么时候清理
     */
    @GetMapping("/admin/overview")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ImageOverviewVO> getOverview() {
        return ResultUtils.success(imageService.getOverview(cleanupRunner.isRunning()));
    }

    /**
     * 最近 30 次清理的记录，新的在前
     */
    @GetMapping("/admin/cleanup/list")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<List<ImageCleanupRunVO>> listCleanupRuns() {
        return ResultUtils.success(imageService.listCleanupRuns(cleanupRunner.isRunning()));
    }

    /**
     * 立即清理一次（在后台跑，页面轮询记录看结果）；已经在清理时返回 40000
     */
    @PostMapping("/admin/cleanup/run")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> runCleanup(HttpServletRequest request) {
        User admin = userService.getLoginUser(request);
        ThrowUtils.throwIf(!cleanupRunner.start(ImageCleanupRun.MANUAL, admin.getId()), ErrorCode.PARAMS_ERROR,
                "正在清理中");
        return ResultUtils.success(true);
    }

    /**
     * 单独设了上传限额的人，最近改的在前
     */
    @GetMapping("/admin/limit/list")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<List<UserImageLimitVO>> listUserLimits() {
        return ResultUtils.success(imageService.listUserLimits());
    }

    /**
     * 给某个人单独设上传限额：为空的项用默认限额，全部为空等于恢复默认。不能给管理员设
     */
    @PostMapping("/admin/limit/update")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> updateUserLimit(@RequestBody UserImageLimitRequest limitRequest,
                                                 HttpServletRequest request) {
        return ResultUtils.success(userImageLimitService.saveLimit(limitRequest, userService.getLoginUser(request)));
    }

    /**
     * 某个人恢复默认限额（id 是用户 id）
     */
    @PostMapping("/admin/limit/delete")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> deleteUserLimit(@RequestBody DeleteRequest deleteRequest) {
        ThrowUtils.throwIf(deleteRequest == null || deleteRequest.getId() == null || deleteRequest.getId() <= 0,
                ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(userImageLimitService.removeLimit(deleteRequest.getId()));
    }

    /**
     * 给 nginx 的 auth_request 用：X-Original-URI 是浏览器要看的图片地址，能看回 204，不能看回 403。
     * 不是给页面调的，所以不进接口文档
     */
    @Hidden
    @GetMapping("/auth")
    public ResponseEntity<Void> auth(@RequestHeader(value = "X-Original-URI", required = false) String uri,
                                     HttpServletRequest request) {
        boolean allowed = imageService.canView(uri, viewer(request));
        return ResponseEntity.status(allowed ? HttpStatus.NO_CONTENT : HttpStatus.FORBIDDEN).build();
    }

    /**
     * 开发环境由后端提供图片（image.serve-raw=true，Vite 把 /img/ 转到这里）；线上关掉，由 nginx 从 OSS 取
     */
    @Hidden
    @GetMapping("/raw/**")
    public void raw(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String path = request.getRequestURI();
        int at = path.indexOf(RAW_PREFIX);
        if (!imageProperties.isServeRaw() || at < 0) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String url = ImageKeys.URL_PREFIX + path.substring(at + RAW_PREFIX.length());
        User viewer = viewer(request);
        if (!imageService.canView(url, viewer)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        ImageFile file = imageService.open(url, viewer);
        if (file == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        response.setContentType(file.contentType());
        response.setHeader("Cache-Control",
                ImageKeys.isPublic(ImageKeys.keyFromUrl(url)) ? "public, max-age=86400" : "private, max-age=300");
        response.setHeader("X-Content-Type-Options", "nosniff");
        try (InputStream in = file.content()) {
            in.transferTo(response.getOutputStream());
        }
    }

    /**
     * 看图的人；没有会话时不新建会话（没登录的人看题目里的图，不该每次都在服务器上留一个会话）
     */
    private User viewer(HttpServletRequest request) {
        return request.getSession(false) == null ? null : userService.getLoginUserPermitNull(request);
    }
}
