package com.vezir.docstudio.engine;

import org.junit.Test;

public class EngineCoreTest {

    @Test
    public void runsExistingEngineSelfTestSuite() {
        EngineSelfTest.main(new String[0]);
    }
}
