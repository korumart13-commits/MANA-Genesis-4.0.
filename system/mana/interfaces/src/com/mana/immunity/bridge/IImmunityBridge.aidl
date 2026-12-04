package com.mana.immunity.bridge;

/** Signature-protected, primitive-only contract between MANA Brain and Immunity. */
interface IImmunityBridge {
    String getSecurityStatusJson();
    void reportManaEvent(String component, String eventType, String details);
    String requestBrainReview(String reason);
    String getPendingBrainActions();
    void acknowledgeBrainAction(String actionId, String result);
}
