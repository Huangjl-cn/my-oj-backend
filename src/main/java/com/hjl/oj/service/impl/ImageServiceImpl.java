package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.chat.ChatImages;
import com.hjl.oj.image.ImageFile;
import com.hjl.oj.image.ImageKeys;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.image.ImageSniffer;
import com.hjl.oj.image.ImageStorage;
import com.hjl.oj.mapper.ImageCleanupRunMapper;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageCleanupRun;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserImageLimit;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.vo.ImageCleanupRunVO;
import com.hjl.oj.model.vo.ImageOverviewVO;
import com.hjl.oj.model.vo.ImageUploadVO;
import com.hjl.oj.model.vo.ImageUsageVO;
import com.hjl.oj.model.vo.UserImageLimitVO;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.ImageService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionFeedbackService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserImageLimitService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 图片：文件在 ImageStorage（线上 OSS），表 image 记谁传的、多大，image_ref 记谁在用。
 * 上传时文件由 Spring 先写到磁盘临时文件，这里只读文件头认格式，再边读边写进存储，不把图片读进内存
 */
@Slf4j
@Service
public class ImageServiceImpl extends ServiceImpl<ImageMapper, Image> implements ImageService {

    /**
     * 「正在被内容用着」：至少有一条引用
     */
    private static final String IN_USE = "select 1 from image_ref r where r.imageId = image.id";

    /**
     * 清理记录留多少天
     */
    static final int RUN_HISTORY_DAYS = 180;

    /**
     * 「图片管理」里列最近几次清理
     */
    static final int RUN_LIST_LIMIT = 30;

    /**
     * 记录停在「进行中」、但现在并没有在清理：服务重启时中断了
     */
    static final String INTERRUPTED = "interrupted";

    /**
     * 头像文件最大多少：页面上传的是 256×256 的 WebP，十几 KB
     */
    static final long AVATAR_MAX_BYTES = 512 * 1024;

    /**
     * 头像单边最多多少像素
     */
    static final int AVATAR_MAX_SIDE = 1024;

    /**
     * 预设头像的标识，比如 avatar_pixel_art_01（图在前端）
     */
    static final Pattern PRESET_AVATAR = Pattern.compile("avatar_[a-z0-9_]{1,48}");

    @Resource
    private ImageStorage imageStorage;

    @Resource
    private ImageProperties imageProperties;

    @Resource
    private UserImageLimitService userImageLimitService;

    @Resource
    private ImageRefService imageRefService;

    @Resource
    private NoteService noteService;

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionFeedbackService questionFeedbackService;

    @Resource
    private ChatImages chatImages;

    @Resource
    private UserService userService;

    @Resource
    private ImageCleanupRunMapper cleanupRunMapper;

    @Override
    public ImageUploadVO upload(MultipartFile file, String purposeValue, User user) {
        ImagePurposeEnum purpose = ImagePurposeEnum.of(purposeValue);
        ThrowUtils.throwIf(purpose == null, ErrorCode.PARAMS_ERROR, "不支持的图片用途");
        ThrowUtils.throwIf(file == null || file.isEmpty(), ErrorCode.PARAMS_ERROR, "请选择图片");
        long size = file.getSize();
        long hardMax = imageProperties.getHardMaxBytes();
        ThrowUtils.throwIf(size > hardMax, ErrorCode.PARAMS_ERROR, "图片超过 " + ImageSizes.format(hardMax));

        ImageSniffer.SniffedImage sniffed;
        try (InputStream in = file.getInputStream()) {
            sniffed = ImageSniffer.sniff(in);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "无法读取图片");
        }
        ThrowUtils.throwIf(sniffed == null, ErrorCode.PARAMS_ERROR, "只支持 PNG、JPEG、GIF、WebP 图片");
        ThrowUtils.throwIf(sniffed.width() > MAX_SIDE || sniffed.height() > MAX_SIDE
                        || (long) sniffed.width() * sniffed.height() > MAX_PIXELS, ErrorCode.PARAMS_ERROR,
                "图片尺寸过大");
        if (purpose == ImagePurposeEnum.AVATAR) {
            // 页面上裁好、缩成小方图再传；头像到处都显示，不收大图和动图
            ThrowUtils.throwIf(sniffed.isGif(), ErrorCode.PARAMS_ERROR, "头像不支持 GIF");
            ThrowUtils.throwIf(size > AVATAR_MAX_BYTES || sniffed.width() > AVATAR_MAX_SIDE
                    || sniffed.height() > AVATAR_MAX_SIDE, ErrorCode.PARAMS_ERROR, "头像图片过大");
        }

        boolean admin = userService.isAdmin(user);
        if (!admin) {
            checkLimits(user.getId(), size, sniffed.isGif(), purpose != ImagePurposeEnum.CHAT);
        }

        // 头像和管理员传的题目图读取不检查；其他人传的题目图要等题目审核通过才所有人能看，笔记图只有能看笔记的人能看，
        // 反馈截图只有反馈的人和管理员能看，聊天图只有会话里的两个人能看
        boolean publicRead = purpose == ImagePurposeEnum.AVATAR || (purpose == ImagePurposeEnum.QUESTION && admin);
        String key = ImageKeys.newKey(publicRead, purpose, sniffed.extension(), LocalDate.now());
        try (InputStream in = file.getInputStream()) {
            imageStorage.put(key, in, size, sniffed.contentType());
        } catch (IOException e) {
            log.error("图片写入存储失败 key={}", key, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图片保存失败");
        }

        Image image = new Image();
        image.setObjectKey(key);
        image.setUserId(user.getId());
        image.setPurpose(purpose.getValue());
        image.setContentType(sniffed.contentType());
        image.setSize((int) size);
        image.setWidth(sniffed.width());
        image.setHeight(sniffed.height());
        boolean saved = false;
        try {
            saved = this.save(image);
        } finally {
            if (!saved) {
                deleteQuietly(key);
            }
        }
        ThrowUtils.throwIf(!saved, ErrorCode.OPERATION_ERROR, "图片保存失败");

        ImageUploadVO vo = new ImageUploadVO();
        vo.setUrl(ImageKeys.url(key));
        vo.setWidth(sniffed.width());
        vo.setHeight(sniffed.height());
        vo.setSize((int) size);
        return vo;
    }

    /**
     * 普通用户的限额（默认限额，单独设过的项用他自己的）：单张大小、每天张数、空间（只算正在用着的图）。
     * 0 张或 0 空间表示不让传
     *
     * @param countsSpace 算不算空间：聊天图会自己过期，不算
     */
    private void checkLimits(long userId, long size, boolean gif, boolean countsSpace) {
        ImageLimits limits = userImageLimitService.getLimits(userId);
        if (limits.getDailyCount() <= 0 || limits.getQuotaBytes() <= 0) {
            throw new BusinessException(ErrorCode.IMAGE_LIMIT_ERROR, "图片上传已关闭");
        }
        long max = gif ? limits.getGifMaxBytes() : limits.getMaxBytes();
        if (size > max) {
            throw new BusinessException(ErrorCode.IMAGE_LIMIT_ERROR,
                    (gif ? "GIF" : "图片") + "超过 " + ImageSizes.format(max));
        }
        long today = todayCount(userId);
        if (today >= limits.getDailyCount()) {
            throw new BusinessException(ErrorCode.IMAGE_LIMIT_ERROR, "今日上传已达 " + today + " 张");
        }
        if (!countsSpace) {
            return;
        }
        long used = usedBytes(userId);
        if (used + size > limits.getQuotaBytes()) {
            throw new BusinessException(ErrorCode.IMAGE_LIMIT_ERROR,
                    "图片空间已满（" + ImageSizes.format(limits.getQuotaBytes()) + "）");
        }
    }

    @Override
    public ImageUsageVO getUsage(User user) {
        boolean admin = userService.isAdmin(user);
        ImageUsageVO vo = new ImageUsageVO();
        vo.setUnlimited(admin);
        vo.setUsedBytes(usedBytes(user.getId()));
        vo.setTodayCount(todayCount(user.getId()));
        vo.setHardMaxBytes(imageProperties.getHardMaxBytes());
        if (admin) {
            vo.setMaxBytes(imageProperties.getHardMaxBytes());
            vo.setGifMaxBytes(imageProperties.getHardMaxBytes());
        } else {
            ImageLimits limits = userImageLimitService.getLimits(user.getId());
            vo.setQuotaBytes(limits.getQuotaBytes());
            vo.setDailyCount(limits.getDailyCount());
            vo.setMaxBytes(limits.getMaxBytes());
            vo.setGifMaxBytes(limits.getGifMaxBytes());
        }
        return vo;
    }

    /**
     * 今天传了几张（从 0 点算）
     */
    long todayCount(long userId) {
        Date start = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        return this.count(new QueryWrapper<Image>().eq("userId", userId).ge("createTime", start));
    }

    /**
     * 正在被内容用着的图一共多少字节；传了没用上、等着被清理的不算，聊天图（会自己过期）也不算
     */
    long usedBytes(long userId) {
        List<Object> sums = this.listObjs(new QueryWrapper<Image>()
                .select("COALESCE(SUM(size), 0)")
                .eq("userId", userId)
                .ne("purpose", ImagePurposeEnum.CHAT.getValue())
                .exists(IN_USE));
        Object first = sums.isEmpty() ? null : sums.get(0);
        return first instanceof Number number ? number.longValue() : 0L;
    }

    @Override
    public boolean canView(String url, User viewer) {
        String key = ImageKeys.keyFromUrl(url);
        if (key == null) {
            return false;
        }
        if (ImageKeys.isPublic(key)) {
            return true;
        }
        // 每张 /img/check/ 的图都问一次：只查要用的列，结果不缓存（删好友、下架要马上生效）
        Image image = this.getOne(new QueryWrapper<Image>().select("id", "userId").eq("objectKey", key));
        if (image == null) {
            return false;
        }
        if (viewer != null && Objects.equals(viewer.getId(), image.getUserId())) {
            return true;
        }
        List<ImageRef> refs = imageRefService.list(new QueryWrapper<ImageRef>().eq("imageId", image.getId()));
        for (ImageRef ref : refs) {
            if (visibleThrough(ref, image.getUserId(), viewer)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 只认上传者自己的内容：别人把这张图的地址抄进自己的笔记或题目，不会让这张图对更多人可见
     */
    private boolean visibleThrough(ImageRef ref, Long ownerId, User viewer) {
        ImagePurposeEnum type = ImagePurposeEnum.of(ref.getRefType());
        if (type == ImagePurposeEnum.NOTE) {
            Note note = noteService.getForVisibility(ref.getRefId());
            return note != null && Objects.equals(note.getUserId(), ownerId) && noteService.isVisibleTo(note, viewer);
        }
        if (type == ImagePurposeEnum.QUESTION) {
            Question question = questionService.getForVisibility(ref.getRefId());
            return question != null && Objects.equals(question.getUserId(), ownerId)
                    && questionService.isVisibleTo(question, viewer);
        }
        if (type == ImagePurposeEnum.FEEDBACK) {
            // 反馈截图：反馈的人自己（上面已经放行）和管理员
            return viewer != null && userService.isAdmin(viewer)
                    && questionFeedbackService.isOwnedBy(ref.getRefId(), ownerId);
        }
        if (type == ImagePurposeEnum.CHAT) {
            return viewer != null
                    && chatImages.isVisibleTo(ref.getRefId(), ownerId, viewer, userService.isAdmin(viewer));
        }
        return false;
    }

    @Override
    public ImageFile open(String url, User viewer) {
        if (!canView(url, viewer)) {
            return null;
        }
        String key = ImageKeys.keyFromUrl(url);
        Image image = findByKey(key);
        if (image == null) {
            return null;
        }
        try {
            return new ImageFile(image.getContentType(), imageStorage.open(key));
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            log.error("图片读取失败 key={}", key, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图片读取失败");
        }
    }

    @Override
    public boolean deleteByAdmin(String url) {
        String key = ImageKeys.keyFromUrl(url);
        ThrowUtils.throwIf(key == null, ErrorCode.PARAMS_ERROR, "不是本站的图片地址");
        Image image = findByKey(key);
        ThrowUtils.throwIf(image == null, ErrorCode.NOT_FOUND_ERROR, "图片不存在");
        try {
            imageStorage.delete(key);
        } catch (IOException e) {
            log.error("图片删除失败 key={}", key, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "图片删除失败");
        }
        this.removeById(image.getId());
        imageRefService.remove(new QueryWrapper<ImageRef>().eq("imageId", image.getId()));
        if (ImageKeys.isAvatarKey(key)) {
            // 用着它当头像的人换回默认头像，免得到处是裂图
            userService.update(new UpdateWrapper<User>()
                    .set("userAvatar", null)
                    .eq("userAvatar", ImageKeys.url(key)));
        }
        log.info("管理员删除图片 key={} 上传者={}", key, image.getUserId());
        return true;
    }

    @Override
    public String checkAvatar(String avatar, Long ownerId) {
        if (avatar == null) {
            return null;
        }
        String value = avatar.trim();
        if (value.isEmpty() || PRESET_AVATAR.matcher(value).matches()) {
            return value;
        }
        String key = ImageKeys.keyFromUrl(value);
        boolean own = false;
        if (key != null && ImageKeys.isAvatarKey(key) && ownerId != null) {
            Image image = findByKey(key);
            own = image != null && Objects.equals(image.getUserId(), ownerId);
        }
        ThrowUtils.throwIf(!own, ErrorCode.PARAMS_ERROR, "头像无效");
        return ImageKeys.url(key);
    }

    @Override
    public ImageCleanupRun cleanup(String triggerType, Long operatorId) {
        ImageCleanupRun run = new ImageCleanupRun();
        run.setTriggerType(triggerType);
        run.setOperatorId(operatorId);
        run.setStatus(ImageCleanupRun.RUNNING);
        run.setDeletedCount(0);
        run.setFreedBytes(0L);
        run.setFailedCount(0);
        run.setMoreLeft(0);
        run.setStartTime(new Date());
        cleanupRunMapper.insert(run);

        int batchSize = Math.max(1, imageProperties.getCleanup().getBatchSize());
        int deleted = 0;
        int failed = 0;
        long freed = 0;
        String firstError = null;
        try {
            // 过期的聊天图先去掉引用，这次就删掉
            expireChatImages();
            // 多取一张，看这次删不删得完
            List<Image> unused = this.list(new QueryWrapper<Image>()
                    .lt("createTime", cleanupCutoff())
                    .notExists(IN_USE)
                    .orderByAsc("id")
                    .last("limit " + (batchSize + 1)));
            run.setMoreLeft(unused.size() > batchSize ? 1 : 0);
            for (Image image : unused.subList(0, Math.min(batchSize, unused.size()))) {
                try {
                    imageStorage.delete(image.getObjectKey());
                    this.removeById(image.getId());
                    deleted++;
                    freed += image.getSize() == null ? 0 : image.getSize();
                } catch (IOException | RuntimeException e) {
                    // 这张下次再删，不影响其他的
                    failed++;
                    if (firstError == null) {
                        firstError = e.getMessage();
                    }
                    log.warn("清理图片失败 key={}：{}", image.getObjectKey(), e.getMessage());
                }
            }
            run.setStatus(ImageCleanupRun.DONE);
            if (failed > 0) {
                run.setMessage(StringUtils.abbreviate(failed + " 张未删：" + firstError, 500));
            }
        } catch (RuntimeException e) {
            log.error("清理图片失败", e);
            run.setStatus(ImageCleanupRun.FAILED);
            run.setMessage(StringUtils.abbreviate(StringUtils.defaultIfBlank(e.getMessage(), "清理失败"), 500));
        }
        run.setDeletedCount(deleted);
        run.setFailedCount(failed);
        run.setFreedBytes(freed);
        run.setEndTime(new Date());
        cleanupRunMapper.updateById(run);
        // 记录只留半年
        cleanupRunMapper.delete(new QueryWrapper<ImageCleanupRun>()
                .lt("startTime", Date.from(LocalDate.now().minusDays(RUN_HISTORY_DAYS)
                        .atStartOfDay(ZoneId.systemDefault()).toInstant())));
        if (deleted > 0 || failed > 0) {
            log.info("清理图片：删了 {} 张（{}），{} 张没删掉", deleted, ImageSizes.format(freed), failed);
        }
        return run;
    }

    private void expireChatImages() {
        try {
            int expired = chatImages.expireRefs();
            if (expired > 0) {
                log.info("清理图片：{} 张聊天图过期", expired);
            }
        } catch (RuntimeException e) {
            // 下次再去掉，不影响删其他没人用的图
            log.warn("去掉过期的聊天图失败：{}", e.getMessage());
        }
    }

    /**
     * 早于这个时间上传、又没人用的图会被清理
     */
    private Date cleanupCutoff() {
        return Date.from(LocalDate.now().minusDays(imageProperties.getCleanup().getGraceDays())
                .atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    @Override
    public ImageOverviewVO getOverview(boolean running) {
        Date cutoff = cleanupCutoff();
        long[] total = countAndBytes(new QueryWrapper<>());
        long[] inUse = countAndBytes(new QueryWrapper<Image>().exists(IN_USE));
        long[] pending = countAndBytes(new QueryWrapper<Image>().notExists(IN_USE).lt("createTime", cutoff));
        long[] waiting = countAndBytes(new QueryWrapper<Image>().notExists(IN_USE).ge("createTime", cutoff));
        ImageProperties.Cleanup config = imageProperties.getCleanup();
        ImageOverviewVO vo = new ImageOverviewVO();
        vo.setTotalCount(total[0]);
        vo.setTotalBytes(total[1]);
        vo.setInUseCount(inUse[0]);
        vo.setInUseBytes(inUse[1]);
        vo.setPendingCount(pending[0]);
        vo.setPendingBytes(pending[1]);
        vo.setWaitingCount(waiting[0]);
        vo.setWaitingBytes(waiting[1]);
        vo.setGraceDays(config.getGraceDays());
        vo.setCleanupEnabled(config.isEnabled());
        if (config.isEnabled()) {
            LocalDateTime next = CronExpression.parse(config.getCron()).next(LocalDateTime.now());
            vo.setNextRunTime(next == null ? null : Date.from(next.atZone(ZoneId.systemDefault()).toInstant()));
        }
        vo.setRunning(running);
        return vo;
    }

    /**
     * 符合条件的图有几张、一共多少字节
     */
    long[] countAndBytes(QueryWrapper<Image> wrapper) {
        List<Map<String, Object>> rows = this.listMaps(
                wrapper.select("COUNT(*) AS cnt", "COALESCE(SUM(size), 0) AS bytes"));
        if (rows.isEmpty() || rows.get(0) == null) {
            return new long[]{0, 0};
        }
        Map<String, Object> row = rows.get(0);
        return new long[]{toLong(row.get("cnt")), toLong(row.get("bytes"))};
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    @Override
    public List<ImageCleanupRunVO> listCleanupRuns(boolean running) {
        List<ImageCleanupRun> runs = cleanupRunMapper.selectList(new QueryWrapper<ImageCleanupRun>()
                .orderByDesc("startTime")
                .last("limit " + RUN_LIST_LIMIT));
        Set<Long> operatorIds = runs.stream()
                .map(ImageCleanupRun::getOperatorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> operatorNames = operatorIds.isEmpty() ? Map.of() : userService.listByIds(operatorIds)
                .stream()
                .collect(Collectors.toMap(User::getId, user -> StringUtils.defaultIfBlank(user.getUserName(),
                        "管理员"), (a, b) -> a));
        boolean liveFound = false;
        List<ImageCleanupRunVO> list = new ArrayList<>(runs.size());
        for (ImageCleanupRun run : runs) {
            ImageCleanupRunVO vo = new ImageCleanupRunVO();
            vo.setId(run.getId());
            vo.setTriggerType(run.getTriggerType());
            vo.setOperatorName(run.getOperatorId() == null ? null : operatorNames.get(run.getOperatorId()));
            String status = run.getStatus();
            if (ImageCleanupRun.RUNNING.equals(status)) {
                // 只有最新的一条「进行中」可能真在跑，其余的是服务重启时中断的
                boolean live = running && !liveFound;
                liveFound = true;
                status = live ? ImageCleanupRun.RUNNING : INTERRUPTED;
            }
            vo.setStatus(status);
            vo.setDeletedCount(run.getDeletedCount());
            vo.setFreedBytes(run.getFreedBytes());
            vo.setFailedCount(run.getFailedCount());
            vo.setMoreLeft(run.getMoreLeft() != null && run.getMoreLeft() == 1);
            vo.setMessage(run.getMessage());
            vo.setStartTime(run.getStartTime());
            vo.setEndTime(run.getEndTime());
            list.add(vo);
        }
        return list;
    }

    @Override
    public List<UserImageLimitVO> listUserLimits() {
        List<UserImageLimit> rows = userImageLimitService.list(new QueryWrapper<UserImageLimit>()
                .orderByDesc("updateTime"));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, User> users = userService.listByIds(rows.stream().map(UserImageLimit::getUserId).toList())
                .stream()
                .collect(Collectors.toMap(User::getId, user -> user, (a, b) -> a));
        List<UserImageLimitVO> list = new ArrayList<>(rows.size());
        for (UserImageLimit row : rows) {
            User user = users.get(row.getUserId());
            if (user == null) {
                // 用户已经删了
                continue;
            }
            UserImageLimitVO vo = new UserImageLimitVO();
            vo.setUserId(user.getId());
            vo.setUserName(user.getUserName());
            vo.setUserAccount(user.getUserAccount());
            vo.setUserAvatar(user.getUserAvatar());
            vo.setMaxBytes(row.getMaxBytes());
            vo.setGifMaxBytes(row.getGifMaxBytes());
            vo.setDailyCount(row.getDailyCount());
            vo.setQuotaBytes(row.getQuotaBytes());
            vo.setUsedBytes(usedBytes(user.getId()));
            vo.setUpdateTime(row.getUpdateTime());
            list.add(vo);
        }
        return list;
    }

    private Image findByKey(String key) {
        return this.getOne(new QueryWrapper<Image>().eq("objectKey", key));
    }

    private void deleteQuietly(String key) {
        try {
            imageStorage.delete(key);
        } catch (IOException | RuntimeException e) {
            log.warn("删除没记上的图片失败 key={}：{}", key, e.getMessage());
        }
    }
}
