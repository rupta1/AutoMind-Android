package com.automind.app.shizuku;

interface IPrivilegedService {
    String getRuntimeIdentity() = 1;
    String runDiagnostic(String diagnosticId) = 2;
    String executeAction(String actionId) = 3;
    String getRadioState() = 4;
    void destroy() = 16777114;
}
