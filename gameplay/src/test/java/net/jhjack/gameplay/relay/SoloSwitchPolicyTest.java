package net.jhjack.gameplay.relay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SoloSwitchPolicyTest {

    @Test
    void soloSwitchRequiresMoreThanTwoTeams() {
        assertFalse(RelaySoloSwitchPolicy.isTeamCountEligible(0));
        assertFalse(RelaySoloSwitchPolicy.isTeamCountEligible(1));
        assertFalse(RelaySoloSwitchPolicy.isTeamCountEligible(2));
        assertTrue(RelaySoloSwitchPolicy.isTeamCountEligible(3));
        assertTrue(RelaySoloSwitchPolicy.isTeamCountEligible(8));
    }
}
