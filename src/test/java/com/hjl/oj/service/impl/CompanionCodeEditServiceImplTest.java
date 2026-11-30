package com.hjl.oj.service.impl;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.companion.CompanionCodeEditDecideRequest;
import com.hjl.oj.model.entity.CompanionMessage;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.service.CompanionMessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CompanionCodeEditServiceImplTest {

    private static final long MESSAGE_ID = 60L;

    private final CompanionMessageService messageService = mock(CompanionMessageService.class);

    private final CompanionCodeEditServiceImpl service = new CompanionCodeEditServiceImpl(messageService);

    private final User me = new User();

    private final CompanionMessage message = new CompanionMessage();

    private CodeEditProposal stored = new CodeEditProposal("hash", List.of(), "code", CodeEditProposal.PENDING);

    @BeforeEach
    void setUp() {
        me.setId(1L);
        message.setId(MESSAGE_ID);
        message.setUserId(1L);
        when(messageService.getById(MESSAGE_ID)).thenReturn(message);
        when(messageService.codeEdits(message)).thenAnswer(invocation -> stored);
        doAnswer(invocation -> {
            stored = invocation.getArgument(1);
            return null;
        }).when(messageService).updateCodeEdits(anyLong(), any());
    }

    @Test
    void aRejectedProposalCanStillBeAcceptedButNotTheOtherWayRound() {
        assertEquals(CodeEditProposal.REJECTED, service.decide(me, request(CodeEditProposal.REJECTED)).status());
        assertEquals(CodeEditProposal.REJECTED, stored.status());

        assertEquals(CodeEditProposal.ACCEPTED, service.decide(me, request(CodeEditProposal.ACCEPTED)).status());
        assertEquals(CodeEditProposal.ACCEPTED, service.decide(me, request(CodeEditProposal.REJECTED)).status());
        assertEquals(CodeEditProposal.ACCEPTED, stored.status());
    }

    @Test
    void oldMessagesWithoutAStatusCanBeDecided() {
        stored = new CodeEditProposal("hash", List.of(), "code", null);

        assertEquals(CodeEditProposal.ACCEPTED, service.decide(me, request(CodeEditProposal.ACCEPTED)).status());
    }

    @Test
    void badDecisionsAndOtherPeoplesMessagesAreRefused() {
        assertEquals(ErrorCode.PARAMS_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.decide(me, request("pending"))).getCode());

        User someoneElse = new User();
        someoneElse.setId(2L);
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), assertThrows(BusinessException.class,
                () -> service.decide(someoneElse, request(CodeEditProposal.ACCEPTED))).getCode());

        stored = null;
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), assertThrows(BusinessException.class,
                () -> service.decide(me, request(CodeEditProposal.ACCEPTED))).getCode());
        verify(messageService, never()).updateCodeEdits(anyLong(), any());
    }

    private static CompanionCodeEditDecideRequest request(String decision) {
        CompanionCodeEditDecideRequest request = new CompanionCodeEditDecideRequest();
        request.setMessageId(MESSAGE_ID);
        request.setDecision(decision);
        return request;
    }
}
