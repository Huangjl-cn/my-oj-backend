package com.hjl.oj.chat;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.image.ImageKeys;
import com.hjl.oj.mapper.ChatConversationMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReportMapper;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.mapper.ImageRefMapper;
import com.hjl.oj.model.entity.ChatConversation;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.ChatReport;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.vo.ChatImageVO;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/**
 * 聊天里的图片。
 * <ul>
 *   <li>先用 purpose=chat 上传（放在 check 下，算每天的张数、不算图片空间），再发一条 type = image 的消息，
 *       content 是地址和宽高（JSON）；引用记成 chat + 消息 id。只认自己传的聊天图。</li>
 *   <li>会话里的两个人能看；发出 chat.image-retention-days（30）天后过期：谁都看不到了，消息显示「图片已过期」。
 *       管理员能看有人举报过的会话里的图。</li>
 *   <li>每天清理图片前先去掉过期的引用（被举报、还没处理的留到处理完），这些图随即被当作没人用的删掉；
 *       撤回、管理员删消息时马上去掉引用。</li>
 * </ul>
 * 只用 mapper，图片和聊天的 service 都可以用它
 */
@Component
public class ChatImages {

    /**
     * 每次最多去掉多少条过期的引用（一次清理最多删 500 张图，剩下的下次）
     */
    static final int EXPIRE_BATCH = 1000;

    @Resource
    private ImageMapper imageMapper;

    @Resource
    private ImageRefMapper imageRefMapper;

    @Resource
    private ChatMessageMapper messageMapper;

    @Resource
    private ChatConversationMapper conversationMapper;

    @Resource
    private ChatReportMapper reportMapper;

    @Resource
    private ChatProperties chatProperties;

    /**
     * 发图时检查：是本人用 purpose=chat 传的、还在的图，否则「图片无效」
     */
    public Image requireOwnImage(String url, long userId) {
        String key = ImageKeys.keyFromUrl(url);
        Image image = key == null ? null : imageMapper.selectOne(new QueryWrapper<Image>().eq("objectKey", key));
        ThrowUtils.throwIf(image == null || !Objects.equals(image.getUserId(), userId)
                        || !ImagePurposeEnum.CHAT.getValue().equals(image.getPurpose()),
                ErrorCode.PARAMS_ERROR, "图片无效");
        return image;
    }

    /**
     * 存进消息 content 的样子：{"url":"/img/check/chat/…","width":1600,"height":900}
     */
    public static String content(Image image) {
        JSONObject json = new JSONObject();
        json.set("url", ImageKeys.url(image.getObjectKey()));
        json.set("width", image.getWidth());
        json.set("height", image.getHeight());
        return json.toString();
    }

    /**
     * 从消息 content 读出图片；撤回、删掉后（content 为空）或读不懂时返回 null
     */
    public static ChatImageVO parse(String content) {
        if (StringUtils.isBlank(content) || !JSONUtil.isTypeJSONObject(content)) {
            return null;
        }
        JSONObject json = JSONUtil.parseObj(content);
        String url = json.getStr("url");
        if (ImageKeys.keyFromUrl(url) == null) {
            return null;
        }
        return new ChatImageVO(url, json.getInt("width"), json.getInt("height"), false);
    }

    /**
     * 发出去了：记下这条消息用着这张图
     */
    public void attach(long imageId, long messageId) {
        ImageRef ref = new ImageRef();
        ref.setImageId(imageId);
        ref.setRefType(ImagePurposeEnum.CHAT.getValue());
        ref.setRefId(messageId);
        try {
            imageRefMapper.insert(ref);
        } catch (DuplicateKeyException e) {
            // 已经记过了
        }
    }

    /**
     * 撤回、删掉了：这条消息不再用图（图过几天被清理，上传的人在那之前还能看）
     */
    public void detach(long messageId) {
        imageRefMapper.delete(new QueryWrapper<ImageRef>()
                .eq("refType", ImagePurposeEnum.CHAT.getValue())
                .eq("refId", messageId));
    }

    /**
     * 这个时间发的图过期了没有
     */
    public boolean isExpired(Date sentTime) {
        return sentTime != null && sentTime.before(expiredBefore());
    }

    /**
     * 早于这个时间发的图过期了
     */
    private Date expiredBefore() {
        Duration retention = Duration.ofDays(chatProperties.getImageRetentionDays());
        return new Date(System.currentTimeMillis() - retention.toMillis());
    }

    /**
     * 看图的人能不能通过这条消息看到这张图（上传的人自己在 ImageService 里已经放行）
     *
     * @param ownerId 图是谁传的：只认他自己发的消息，地址被抄进别人的消息不算
     * @param admin   看图的人是管理员
     */
    public boolean isVisibleTo(long messageId, Long ownerId, User viewer, boolean admin) {
        if (viewer == null) {
            return false;
        }
        ChatMessage message = messageMapper.selectOne(new QueryWrapper<ChatMessage>()
                .select("id", "conversationId", "senderId", "recalled", "createTime")
                .eq("id", messageId));
        if (message == null || !Objects.equals(message.getSenderId(), ownerId)
                || Objects.equals(message.getRecalled(), 1)) {
            return false;
        }
        ChatConversation conversation = conversationMapper.selectOne(new QueryWrapper<ChatConversation>()
                .select("id", "userLow", "userHigh")
                .eq("id", message.getConversationId()));
        if (conversation == null) {
            return false;
        }
        boolean member = Objects.equals(conversation.getUserLow(), viewer.getId())
                || Objects.equals(conversation.getUserHigh(), viewer.getId());
        if (member && !isExpired(message.getCreateTime())) {
            return true;
        }
        // 管理员处理举报时要看被举报的消息和前后几条
        return admin && reportMapper.exists(new QueryWrapper<ChatReport>().eq("conversationId", conversation.getId()));
    }

    /**
     * 清理图片前调用：去掉过期的聊天图的引用（被举报、还没处理的留着），返回去掉了几条
     */
    public int expireRefs() {
        Date before = expiredBefore();
        int removed = 0;
        while (true) {
            List<Long> ids = imageRefMapper.selectExpiredChatRefIds(before, EXPIRE_BATCH);
            if (ids.isEmpty()) {
                return removed;
            }
            int deleted = imageRefMapper.deleteByIds(ids);
            removed += deleted;
            if (ids.size() < EXPIRE_BATCH || deleted == 0) {
                return removed;
            }
        }
    }
}
