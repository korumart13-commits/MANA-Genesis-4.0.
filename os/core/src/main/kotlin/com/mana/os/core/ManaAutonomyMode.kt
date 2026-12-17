package com.mana.os.core

/**
 * Separates unrestricted experimentation in an isolated simulator from actions
 * against the owner's real Android device.
 *
 * AUTONOMOUS_SANDBOX intentionally permits every simulated action: the sandbox
 * host, not this policy, must ensure simulated files/apps/network are not backed
 * by real device resources.
 */
enum class ManaExecutionEnvironment {
    ISOLATED_SANDBOX,
    REAL_DEVICE
}

enum class ManaAutonomyMode {
    AUTONOMOUS_SANDBOX,
    ASSISTED_DEVICE,
    READ_ONLY
}

enum class ManaActionRisk {
    OBSERVE,
    MODIFY_SANDBOX,
    MODIFY_DEVICE,
    PRIVILEGED_DEVICE,
    EXTERNAL_SIDE_EFFECT
}

enum class ManaActionDecision {
    ALLOW,
    REQUIRE_OWNER_APPROVAL,
    DENY
}

object ManaAutonomyPolicy {
    fun decide(
        mode: ManaAutonomyMode,
        environment: ManaExecutionEnvironment,
        risk: ManaActionRisk
    ): ManaActionDecision {
        if (environment == ManaExecutionEnvironment.ISOLATED_SANDBOX) {
            return if (mode == ManaAutonomyMode.READ_ONLY && risk != ManaActionRisk.OBSERVE) {
                ManaActionDecision.DENY
            } else {
                ManaActionDecision.ALLOW
            }
        }

        return when (mode) {
            ManaAutonomyMode.READ_ONLY ->
                if (risk == ManaActionRisk.OBSERVE) ManaActionDecision.ALLOW else ManaActionDecision.DENY
            ManaAutonomyMode.ASSISTED_DEVICE ->
                if (risk == ManaActionRisk.OBSERVE) ManaActionDecision.ALLOW
                else ManaActionDecision.REQUIRE_OWNER_APPROVAL
            ManaAutonomyMode.AUTONOMOUS_SANDBOX ->
                if (risk == ManaActionRisk.OBSERVE) ManaActionDecision.ALLOW
                else ManaActionDecision.DENY
        }
    }
}
