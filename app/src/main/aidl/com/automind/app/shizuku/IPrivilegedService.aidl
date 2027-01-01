package com.automind.app.shizuku;

interface IPrivilegedService {
    String getRuntimeIdentity();
    String runDiagnostic(String diagnosticId);
    void destroy() = 16777114;
}
