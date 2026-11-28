// Root certificates used to VERIFY Firebase / Google TLS servers.
//
// This placeholder intentionally contains no certificate, so the cloud link stays disabled
// (the firmware never connects without verification).
//
// Generate the real file on your PC (downloads Google Trust Services roots from https://pki.goog):
//     ./scripts/make-root-ca.sh
// which overwrites this file with SG_ROOT_CA_CONFIGURED 1 and the PEM bundle.
#pragma once
#define SG_ROOT_CA_CONFIGURED 0
static const char SG_ROOT_CA[] = "";
