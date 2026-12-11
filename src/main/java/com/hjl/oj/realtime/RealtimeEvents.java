package com.hjl.oj.realtime;

/**
 * 推给浏览器的事件名（前端 services/realtime.ts 同名）
 */
public final class RealtimeEvents {

    /**
     * 连上了：页面重新拉一遍未读和会话，补上断线期间漏掉的
     */
    public static final String READY = "ready";

    /**
     * 没登录或被封号：页面不再重连
     */
    public static final String DENIED = "denied";

    /**
     * 新消息（发给双方，发的人的其他标签页也收到），data 是 ChatMessageVO
     */
    public static final String MESSAGE = "message";

    /**
     * 撤回，data 是 {conversationId, messageId, removed}；removed 为 true 是管理员因举报删掉的
     */
    public static final String RECALL = "recall";

    /**
     * 表情回应变了，data 是 {conversationId, messageId, reactions}（这条消息现在全部的回应）
     */
    public static final String REACTION = "reaction";

    /**
     * 我在别的标签页读了，data 是 {conversationId, lastReadId}
     */
    public static final String READ = "read";

    /**
     * 我的会话设置变了（置顶、免打扰、删除、标为完成），data 是 {conversationId}
     */
    public static final String CONVERSATION = "conversation";

    /**
     * 好友关系变了，data 是 {kind}：request 收到申请 / added 成了好友 / removed 删了好友 / blocked 拉黑或解除
     */
    public static final String FRIEND = "friend";

    /**
     * 好友上线、下线或改了「显示在线状态」，data 是 FriendPresenceVO（online 为空：看不到了）；
     * userId 是我自己时，是我在别的标签页改了这个开关，重新拉 /friend/presence
     */
    public static final String PRESENCE = "presence";

    /**
     * 新通知（举报、题目反馈、题目审核的结果），data 是 NotificationVO
     */
    public static final String NOTIFICATION = "notification";

    /**
     * 我在别的标签页读了通知、标为完成或移回列表，data 是 {unread, done}
     */
    public static final String NOTIFICATION_STATE = "notification-state";

    /**
     * 我的提交判题进度变了：开始判、判完、排队的位置变了（JudgeQueueStatus），
     * data 是 QuestionSubmitQueueStatusVO（submissionId、status、aheadCount、queueLength）
     */
    public static final String JUDGE = "judge";

    private RealtimeEvents() {
    }
}
