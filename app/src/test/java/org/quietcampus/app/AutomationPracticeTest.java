package org.quietcampus.app;

import org.junit.jupiter.api.Test;

class AutomationPracticeTest {
    @Test void unresolvedOnlyPromptsToVerifyThenRecoversFromReceipts() throws Exception {
        Main.main(new String[]{"--automation-demo", "quiz", "assignment", "--late-receipt"});
    }

    @Test void manualByDefaultAndSelectiveDelegation() throws Exception {
        Main.main(new String[]{"--automation-demo"});
        Main.main(new String[]{"--automation-demo", "assignment"});
        Main.main(new String[]{"--automation-demo", "quiz"});
    }
    @Test void taskRoutingSurvivesAnEncryptedRestart() throws Exception {
        AutomationPractice.run();
    }
}
