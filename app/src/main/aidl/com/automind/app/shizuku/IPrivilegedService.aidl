package com.automind.app.shizuku;

interface IPrivilegedService {
    String getRuntimeIdentity() = 1;
    String runDiagnostic(String diagnosticId) = 2;
    void destroy() = 16777114;
}
