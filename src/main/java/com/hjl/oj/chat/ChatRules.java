package com.hjl.oj.chat;

import com.hjl.oj.model.enums.MessagePermissionEnum;

/**
 * 会话状态和「能不能发」的规则，不碰数据库，方便单独测试。
 * <p>不是好友时：每人先能发一条；对方回复了（对方在这个会话里发过消息）就能接着聊。删好友、拉黑时
 * 两边的「发过消息」被清掉，回到只能各发一条的状态。
 */
public final class ChatRules {

    private ChatRules() {
    }

    /**
     * 会话对「我」来说是什么状态（返回给前端的 state）
     */
    public enum State {
        /**
         * 好友
         */
        FRIEND("friend"),
        /**
         * 不是好友，但两个人都发过消息：可以接着聊
         */
        OPEN("open"),
        /**
         * 我先发了一条，对方还没回：不能再发
         */
        WAITING("waiting"),
        /**
         * 对方先发了一条，我还没回：在「陌生人消息」里，我回复了就能接着聊
         */
        REQUEST("request"),
        /**
         * 谁都还没发过
         */
        NEW("new"),
        /**
         * 我拉黑了对方
         */
        BLOCKED("blocked"),
        /**
         * 对方的账号已经删除
         */
        GONE("gone");

        private final String value;

        State(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    /**
     * 能不能发：refusal 为空就能发；greeting = 这是不是一条给陌生人的「第一条」（计入每天打招呼的人数）
     */
    public record SendCheck(String refusal, boolean greeting) {

        public boolean allowed() {
            return refusal == null;
        }

        static SendCheck ok(boolean greeting) {
            return new SendCheck(null, greeting);
        }

        static SendCheck refuse(String refusal) {
            return new SendCheck(refusal, false);
        }
    }

    public static State state(boolean peerGone, boolean iBlocked, boolean friend, boolean mineSent, boolean peerSent) {
        if (peerGone) {
            return State.GONE;
        }
        if (iBlocked) {
            return State.BLOCKED;
        }
        if (friend) {
            return State.FRIEND;
        }
        if (mineSent && peerSent) {
            return State.OPEN;
        }
        if (mineSent) {
            return State.WAITING;
        }
        return peerSent ? State.REQUEST : State.NEW;
    }

    /**
     * 发卡片（分享）在 checkSend 之外多的规则：好友什么都能发；不是好友时笔记、题单不能发（要开权限），
     * 其他卡片要等聊起来（或者对方先发来、我这是回复）才能发，第一条只能是文字
     *
     * @return 不能发的原因；能发为空
     */
    public static String cardRefusal(State state, boolean grantsAccess) {
        if (state == State.FRIEND) {
            return null;
        }
        if (grantsAccess) {
            return "笔记和题单只能发给好友";
        }
        if (state == State.OPEN || state == State.REQUEST) {
            return null;
        }
        return state == State.WAITING ? "对方回复前只能发一条" : "第一条消息只能是文字";
    }

    /**
     * 表情回应：好友和已经聊起来的陌生人才能回应；陌生人消息里（谁还没回）不能
     *
     * @return 不能回应的原因；能回应为空
     */
    public static String reactionRefusal(State state, boolean blockedByPeer) {
        if (state == State.GONE) {
            return "对方的账号已注销";
        }
        if (state == State.BLOCKED) {
            return "你已拉黑对方";
        }
        if (blockedByPeer) {
            return "对方不接收你的消息";
        }
        return state == State.FRIEND || state == State.OPEN ? null : "聊起来之后才能回应";
    }

    /**
     * @param blockedByPeer   对方拉黑了我（不告诉我是拉黑，只说对方不接收）
     * @param peerPermission  对方设的「谁能给我发消息」
     * @param greetingsToday  我今天已经给几个陌生人先打过招呼
     */
    public static SendCheck checkSend(State state, boolean blockedByPeer, MessagePermissionEnum peerPermission,
                                      long greetingsToday, int greetingsPerDay) {
        if (state == State.GONE) {
            return SendCheck.refuse("对方的账号已注销");
        }
        if (state == State.BLOCKED) {
            return SendCheck.refuse("你已拉黑对方");
        }
        if (blockedByPeer) {
            return SendCheck.refuse("对方不接收你的消息");
        }
        return switch (state) {
            case FRIEND, OPEN, REQUEST -> SendCheck.ok(false);
            case WAITING -> SendCheck.refuse("对方回复前只能发一条");
            default -> {
                if (peerPermission == MessagePermissionEnum.FRIENDS) {
                    yield SendCheck.refuse("对方只接收好友的消息");
                }
                if (greetingsToday >= greetingsPerDay) {
                    yield SendCheck.refuse("今天打招呼的人太多了，明天再来");
                }
                yield SendCheck.ok(true);
            }
        };
    }
}
