package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.image.ImageFile;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageCleanupRun;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ImageCleanupRunVO;
import com.hjl.oj.model.vo.ImageOverviewVO;
import com.hjl.oj.model.vo.ImageUploadVO;
import com.hjl.oj.model.vo.ImageUsageVO;
import com.hjl.oj.model.vo.UserImageLimitVO;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 用户上传的图片：上传（检查格式、大小、限额）、能不能看、管理员删除、清理没人用的图
 */
public interface ImageService extends IService<Image> {

    /**
     * 单边最多多少像素（WebP 本身最大 16383）
     */
    int MAX_SIDE = 16384;

    /**
     * 最多多少像素：再大浏览器解码时内存吃不消（长截图 1600×12000 也在范围内）
     */
    long MAX_PIXELS = 25_000_000L;

    /**
     * 上传一张图
     *
     * @param purpose question（题面、题解）/ note（笔记）/ avatar（头像：不超过 1024×1024、512KB，不收 GIF）
     */
    ImageUploadVO upload(MultipartFile file, String purpose, User user);

    /**
     * 我的图片用量和限额
     */
    ImageUsageVO getUsage(User user);

    /**
     * 这个人能不能看这张图：pub 下的都能看；check 下的，上传的人能看，
     * 或者他能看到上传者自己的、用着这张图的某篇笔记或题目
     *
     * @param url    图片地址（/img/… ，可以带 ? 和域名）
     * @param viewer 没登录时为 null
     */
    boolean canView(String url, User viewer);

    /**
     * 打开一张图给人看（开发环境由后端提供图片时用）；看不了或没有这张图返回 null
     */
    ImageFile open(String url, User viewer);

    /**
     * 管理员立刻删掉一张图（文件、记录和引用），不等清理；删的是头像时，用着它的人换回默认头像
     */
    boolean deleteByAdmin(String url);

    /**
     * 检查要存进用户资料的头像：预设头像的标识（avatar_ 开头，图在前端）、空（默认头像），
     * 或这个用户自己传的头像图片（存成 /img/pub/avatar/… ，去掉域名和 ?）。都不是时抛 PARAMS_ERROR「头像无效」
     *
     * @param avatar  null 表示不改，原样返回 null
     * @param ownerId 头像的主人；新建用户时为 null，只能用预设头像
     * @return 要存的值
     */
    String checkAvatar(String avatar, Long ownerId);

    /**
     * 删掉上传超过几天、又没有任何内容在用的图（每次最多删 image.cleanup.batch-size 张），
     * 并记一条清理记录。由 ImageCleanupRunner 调用，保证同一时间只跑一个
     *
     * @param triggerType ImageCleanupRun.SCHEDULE / MANUAL
     * @param operatorId  手动清理的管理员，定时的为 null
     */
    ImageCleanupRun cleanup(String triggerType, Long operatorId);

    /**
     * 「图片管理」的概览
     *
     * @param running 现在是不是正在清理
     */
    ImageOverviewVO getOverview(boolean running);

    /**
     * 最近的清理记录，新的在前
     *
     * @param running 现在是不是正在清理（不在清理时，还停在「进行中」的记录是服务重启中断的）
     */
    List<ImageCleanupRunVO> listCleanupRuns(boolean running);

    /**
     * 单独设了上传限额的人（最近改的在前），带上他们现在用了多少空间
     */
    List<UserImageLimitVO> listUserLimits();
}
