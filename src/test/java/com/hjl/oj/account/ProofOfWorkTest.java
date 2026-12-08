package com.hjl.oj.account;

import com.hjl.oj.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProofOfWorkTest {

    private final AtomicLong now = new AtomicLong(1_700_000_000_000L);

    private final AccountProperties properties = new AccountProperties();

    private ProofOfWork pow;

    @BeforeEach
    void setUp() {
        // 测试里用低难度，几百次就能算出来
        properties.setPowDifficulty(8);
        properties.setPowLoginDifficulty(10);
        pow = new ProofOfWork(properties, now::get);
    }

    @Test
    void aSolvedChallengePassesOnce() {
        ProofOfWork.Challenge challenge = pow.issue(ProofOfWork.EMAIL);
        assertEquals(8, challenge.difficulty());
        String nonce = solve(challenge);
        assertDoesNotThrow(() -> pow.verify(challenge.challenge(), nonce, ProofOfWork.EMAIL));
        // 同一道题不能再用
        assertThrows(BusinessException.class, () -> pow.verify(challenge.challenge(), nonce, ProofOfWork.EMAIL));
    }

    @Test
    void wrongAnswersPurposesAndTamperingFail() {
        ProofOfWork.Challenge challenge = pow.issue(ProofOfWork.EMAIL);
        String nonce = solve(challenge);
        assertFalse(pow.check(challenge.challenge(), nonce, ProofOfWork.LOGIN));
        assertFalse(pow.check(challenge.challenge(), wrongNonce(challenge), ProofOfWork.EMAIL));
        assertFalse(pow.check(challenge.challenge(), "abc", ProofOfWork.EMAIL));
        assertFalse(pow.check(challenge.challenge(), "", ProofOfWork.EMAIL));
        // 改低难度：签名对不上
        String easier = challenge.challenge().replace(".email.8.", ".email.1.");
        assertFalse(pow.check(easier, nonce, ProofOfWork.EMAIL));
        assertFalse(pow.check("v1.email.8.1.x.y", "1", ProofOfWork.EMAIL));
        assertFalse(pow.check(null, nonce, ProofOfWork.EMAIL));
        assertTrue(pow.check(challenge.challenge(), nonce, ProofOfWork.EMAIL));
    }

    @Test
    void expiredChallengesFail() {
        ProofOfWork.Challenge challenge = pow.issue(ProofOfWork.EMAIL);
        String nonce = solve(challenge);
        now.addAndGet((properties.getPowTtlSeconds() + 1) * 1000L);
        assertFalse(pow.check(challenge.challenge(), nonce, ProofOfWork.EMAIL));
    }

    @Test
    void loginChallengesAreHarderAndUnknownPurposesUseTheEmailOne() {
        assertEquals(10, pow.issue(ProofOfWork.LOGIN).difficulty());
        ProofOfWork.Challenge other = pow.issue("whatever");
        assertEquals(8, other.difficulty());
        assertTrue(pow.check(other.challenge(), solve(other), ProofOfWork.EMAIL));
    }

    @Test
    void leadingZeroBitsCountsAcrossBytes() {
        assertEquals(0, ProofOfWork.leadingZeroBits(new byte[]{(byte) 0x80}));
        assertEquals(3, ProofOfWork.leadingZeroBits(new byte[]{0x10}));
        assertEquals(12, ProofOfWork.leadingZeroBits(new byte[]{0, 0x0f}));
        assertEquals(16, ProofOfWork.leadingZeroBits(new byte[]{0, 0}));
    }

    private static String solve(ProofOfWork.Challenge challenge) {
        for (long nonce = 0; ; nonce++) {
            byte[] hash = ProofOfWork.sha256(challenge.challenge() + nonce);
            if (ProofOfWork.leadingZeroBits(hash) >= challenge.difficulty()) {
                return String.valueOf(nonce);
            }
        }
    }

    private static String wrongNonce(ProofOfWork.Challenge challenge) {
        for (long nonce = 0; ; nonce++) {
            byte[] hash = ProofOfWork.sha256(challenge.challenge() + nonce);
            if (ProofOfWork.leadingZeroBits(hash) < challenge.difficulty()) {
                return String.valueOf(nonce);
            }
        }
    }
}
