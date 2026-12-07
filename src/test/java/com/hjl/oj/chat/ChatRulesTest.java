package com.hjl.oj.chat;

import com.hjl.oj.model.enums.MessagePermissionEnum;
import org.junit.jupiter.api.Test;

import static com.hjl.oj.chat.ChatRules.State;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatRulesTest {

    private static final MessagePermissionEnum ALL = MessagePermissionEnum.ALL;

    @Test
    void stateFollowsWhoHasSent() {
        assertEquals(State.NEW, ChatRules.state(false, false, false, false, false));
        assertEquals(State.WAITING, ChatRules.state(false, false, false, true, false));
        assertEquals(State.REQUEST, ChatRules.state(false, false, false, false, true));
        assertEquals(State.OPEN, ChatRules.state(false, false, false, true, true));
        assertEquals(State.FRIEND, ChatRules.state(false, false, true, false, false));
    }

    @Test
    void goneAndBlockedComeFirst() {
        assertEquals(State.GONE, ChatRules.state(true, true, true, true, true));
        assertEquals(State.BLOCKED, ChatRules.state(false, true, true, true, true));
    }

    @Test
    void aStrangerCanSendOneGreeting() {
        ChatRules.SendCheck first = ChatRules.checkSend(State.NEW, false, ALL, 0, 20);
        assertTrue(first.allowed());
        assertTrue(first.greeting());

        ChatRules.SendCheck second = ChatRules.checkSend(State.WAITING, false, ALL, 1, 20);
        assertFalse(second.allowed());
        assertEquals("对方回复前只能发一条", second.refusal());
    }

    @Test
    void replyingOpensTheChat() {
        ChatRules.SendCheck reply = ChatRules.checkSend(State.REQUEST, false, MessagePermissionEnum.FRIENDS, 99, 20);
        assertTrue(reply.allowed());
        assertFalse(reply.greeting());
        assertTrue(ChatRules.checkSend(State.OPEN, false, ALL, 0, 20).allowed());
        assertTrue(ChatRules.checkSend(State.FRIEND, false, MessagePermissionEnum.FRIENDS, 0, 20).allowed());
    }

    @Test
    void friendsOnlyPeopleDoNotTakeGreetings() {
        ChatRules.SendCheck check = ChatRules.checkSend(State.NEW, false, MessagePermissionEnum.FRIENDS, 0, 20);
        assertEquals("对方只接收好友的消息", check.refusal());
    }

    @Test
    void greetingsAreLimitedPerDay() {
        ChatRules.SendCheck check = ChatRules.checkSend(State.NEW, false, ALL, 20, 20);
        assertEquals("今天打招呼的人太多了，明天再来", check.refusal());
    }

    @Test
    void blockedEitherWayCannotSend() {
        assertEquals("你已拉黑对方", ChatRules.checkSend(State.BLOCKED, false, ALL, 0, 20).refusal());
        assertEquals("对方不接收你的消息", ChatRules.checkSend(State.FRIEND, true, ALL, 0, 20).refusal());
        assertEquals("对方的账号已注销", ChatRules.checkSend(State.GONE, false, ALL, 0, 20).refusal());
    }

    @Test
    void friendsCanSendAnyCard() {
        assertNull(ChatRules.cardRefusal(State.FRIEND, true));
        assertNull(ChatRules.cardRefusal(State.FRIEND, false));
    }

    @Test
    void strangersOnlyGetPublicCardsOnceTheyAreTalking() {
        assertNull(ChatRules.cardRefusal(State.OPEN, false));
        // 对方先发来，我用卡片回复也行
        assertNull(ChatRules.cardRefusal(State.REQUEST, false));
        assertEquals("第一条消息只能是文字", ChatRules.cardRefusal(State.NEW, false));
        assertEquals("对方回复前只能发一条", ChatRules.cardRefusal(State.WAITING, false));
    }

    @Test
    void notesAndListsAreForFriendsOnly() {
        assertEquals("笔记和题单只能发给好友", ChatRules.cardRefusal(State.OPEN, true));
        assertEquals("笔记和题单只能发给好友", ChatRules.cardRefusal(State.REQUEST, true));
    }

    @Test
    void reactionsNeedATalkingChat() {
        assertNull(ChatRules.reactionRefusal(ChatRules.State.FRIEND, false));
        assertNull(ChatRules.reactionRefusal(ChatRules.State.OPEN, false));
        assertEquals("聊起来之后才能回应", ChatRules.reactionRefusal(ChatRules.State.REQUEST, false));
        assertEquals("聊起来之后才能回应", ChatRules.reactionRefusal(ChatRules.State.WAITING, false));
        assertEquals("你已拉黑对方", ChatRules.reactionRefusal(ChatRules.State.BLOCKED, false));
        assertEquals("对方不接收你的消息", ChatRules.reactionRefusal(ChatRules.State.FRIEND, true));
        assertEquals("对方的账号已注销", ChatRules.reactionRefusal(ChatRules.State.GONE, false));
    }
}
