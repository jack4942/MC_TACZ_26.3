// TaCZ -> NeoForge 26.3 : M0 build baseline
//
// This file is a STARTING POINT, not a finished build script.
// Derived from origin/1.21.1 build.gradle.kts, with the 26.3 toolchain applied.
// Verified 2026-11-08: NeoForge 26.3.0.101 / MDG 2.0.148 / Gradle >= 9.1.0 / Java 25.
//
// Expected first result: a LOT of compile errors. That is the input for
// scripts/dump-errors.sh + the staged worklist, not a failure of this file.
//
// 26.x changes applied here vs 1.21.1:
//   - Java 21 -> 25, options.release = 25
//   - Gradle 8.12 -> 9.1.0+
//   - MDG 2.0.74 -> 2.0.148
//   - Parchment removed (26.1+ ships official names, no obfuscation)
//   - MixinGradle / refmap: not needed on 26.x, do not add them back
//   - neoforge.mods.toml: no modLoader/loaderVersion, mixin configs trimmed
//
// TODO(M0): confirm the MDG 2.0.148 equivalent of additionalRuntimeClasspath
//          on Gradle 9. The 1.21.1 build used
//          additionalRuntimeClasspathConfiguration(...) inside runs.configureEach.
//          Verify against docs.neoforged.net/toolchain/docs/plugins/mdg before
//          re-enabling; if it was removed, use the documented replacement.

plugins {
    alias(libs.plugins.moddev)
}

val id = project.property("mod_id") as String
group = project.property("maven_group") as String
version = project.property("mod_version") as String

base {
    archivesName.set(project.property("archives_base_name") as String)
}

neoForge {
    version = libs.versions.neoforge.asProvider().get()

    // No parchment {} block: Mojang ships official parameter names since 26.1.
    validateAccessTransformers = true

    runs {
        configureEach {
            systemProperty("forge.logging.console.level", "debug")
            // TODO(M0): restore runtime libraries with the MDG 2.0.148 API.
            // dependencies {
            //     additionalRuntimeClasspathConfiguration(libs.org.apache.commons.math3)
            //     additionalRuntimeClasspathConfiguration(libs.com.github.figuraMC.luaj.core)
            //     additionalRuntimeClasspathConfiguration(libs.com.github.figuraMC.luaj.jse)
            //     additionalRuntimeClasspathConfiguration(libs.org.apache.bcel)
            // }
        }

        create("client") {
            client()
            gameDirectory = file("run/client_a")
            // M62: dev-only in-game smoke channel. Pass -PtaczQuickPlayWorld=<worldId>
            // to auto-join a singleplayer world (prepare with scripts/prepare-ingame-world.sh)
            // and enable the ScopePass self-test. Without the property the behaviour is
            // exactly the M60/M61 baseline: title screen only, self-test disabled.
            val quickPlayWorld = project.findProperty("taczQuickPlayWorld")?.toString()?.takeIf { it.isNotBlank() }
            if (quickPlayWorld != null) {
                // M139: window size override for visual audits, e.g. -PtaczScreen=1920x1080.
                // The default run window is 854x480, where the first-person gun is only
                // ~200 px wide — far too small to judge texture/shading quality against
                // 1.20.1 reference shots.
                val screenArgs = project.findProperty("taczScreen")?.toString()
                    ?.split('x')?.takeIf { it.size == 2 }
                    ?.let { listOf("--width", it[0].trim(), "--height", it[1].trim()) }
                    ?: emptyList()
                programArguments = listOf("--quickPlaySingleplayer", quickPlayWorld) + screenArgs
                systemProperty("tacz.dev.scopeSelfTest", "true")
                // M67: 截图阶段机结束后正常停止客户端，dev 冒烟无需人工关窗口、
                // 也不会被外层 timeout 判成 FAILED。默认 runClient 完全不受影响。
                systemProperty("tacz.dev.autoExit", "true")
                // M66: 对照实验开关 —— 装枪但不装镜，把 ScopePass 通道完全排除，
                // 用来区分「第一人称通道本身的问题」与「镜片段回放的问题」。
                if (project.findProperty("taczDevNoScope")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noScope", "true")
                }
                // M76: jump straight to the first-person particle A/B stages, before any
                // firing recoil can move the camera.
                if (project.findProperty("taczFpParticleOnly")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.fpParticleOnly", "true")
                }
                // M131: dump billboard view-space size/position for the muzzle flash.
                if (project.findProperty("taczBillboardDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.billboardDiag", "true")
                }
                // M131: shoot the flash at its real gun-pack scale instead of the
                // 12x probe magnification used for pixel forensics.
                val probeFlashScale = project.findProperty("taczProbeFlashScale")?.toString()
                if (probeFlashScale != null) systemProperty("tacz.dev.probeFlashScale", probeFlashScale)
                // M83: put ammo boxes in several states in the hotbar for the model probe.
                // M88: skip the third-person item transform and blow the gun up, for the pose probe.
                if (project.findProperty("taczTpGunBoost")?.toString()?.toFloatOrNull() != null) {
                    systemProperty("tacz.dev.tpGunBoost", project.property("taczTpGunBoost").toString())
                }
                if (project.findProperty("taczTpGunCalib")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunCalib", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczVertexProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.vertexProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpNoLod")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpNoLod", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunRt")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunRt", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunSolid")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunSolid", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunCutoutCull")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunCutoutCull", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunTranslucent")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunTranslucent", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunCube")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunCube", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunLift")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunLift", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                if (project.findProperty("taczTpGunTint")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpGunTint", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                // M93: third-person fire animation A/B (LOD vs high-poly model).
                if (project.findProperty("taczTpFireDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpFireDiag", "true")
                }
                // M87: diagnose the three user-reported in-game issues.
                if (project.findProperty("taczUserBugDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.userBugDiag", "true")
                }
                // M100: A4 thermal scope visual layer — equip reap_ir (THERMAL_WHITE_HOT)
                // and cycle VisionMode 3/4/5 in the ADS lens composite for pixel A/B.
                if (project.findProperty("taczThermalScope")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.thermalScope", "true")
                }
                // M101: trigger a full resource reload while ADS, then re-ADS and screenshot,
                // verifying the scope dispatcher's cached AtlasManager is rebuilt, not stale.
                if (project.findProperty("taczReloadScope")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.reloadScope", "true")
                }
                // M102: summon a static cow in front of the player as a heat-source fixture.
                if (project.findProperty("taczThermalFixture")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.thermalFixture", "true")
                }
                // M130: reuse the ADS lens probe with a different gun / attachment.
                val probeScope = project.findProperty("taczScopeId")?.toString()
                val probeGun = project.findProperty("taczGunId")?.toString()
                if (probeScope != null) systemProperty("tacz.dev.scopeId", probeScope)
                if (probeGun != null) systemProperty("tacz.dev.gunId", probeGun)
                // M140: gate for the scope-hole A/B. With it on, the first-person gun keeps its
                // geometry (no hole cut) and the division-plate fallback is skipped — i.e. the
                // pre-M140 look, useful when comparing one lens against another.
                if (project.findProperty("taczNoScopeHole")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noScopeHole", "true")
                }
                if (project.findProperty("taczNoHandRender")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noHandRender", "true")
                }
                val probeModelFov = project.findProperty("taczModelFov")?.toString()
                if (probeModelFov != null) systemProperty("tacz.dev.modelFov", probeModelFov)
                // M149: sweep the hand FOV inside one run, so the gun-size calibration
                // is not poisoned by scene drift between two separate launches.
                if (project.findProperty("taczFovSweep")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.fovSweep", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M150: pitch ladder with matched plate, to split "base translation differs"
                // from "pitch coefficient differs" in the first-person gun pose.
                if (project.findProperty("taczPoseLadder")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.poseLadder", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M152: frame-by-frame burst while firing, to time the muzzle flash
                // against the shot and to see which way the shell leaves the port.
                if (project.findProperty("taczFireProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.fireProbe", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                // M157: shoot the lens retreat frame by frame — full ADS, then three
                // shrinking-progress frames while un-aiming, then one during a reload.
                if (project.findProperty("taczScopeExitProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.scopeExitProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                // M160: sweep the ADS push-back distance (eye relief). -0.72 is the
                // M136-accepted baseline; larger values bring the ocular toward the eye.
                val probeAdsZ = project.findProperty("taczAdsArmZ")?.toString()
                if (probeAdsZ != null) systemProperty("tacz.dev.adsArmZ", probeAdsZ)
                // M158: A/B the analytic rim ring. 0 removes it so the frame is whatever
                // the ocular geometry itself draws — the check for "does the port really
                // have per-scope frame shapes, or only one circle?".
                val probeRim = project.findProperty("taczScopeRim")?.toString()
                if (probeRim != null) systemProperty("tacz.dev.rimWidth", probeRim)
                // M158: skip the lens composite entirely, leaving only the geometric hole.
                // Tells apart "the circular edge is the composite's own falloff" from
                // "the circular edge is the ocular geometry".
                if (project.findProperty("taczNoLens")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noLens", "true")
                }
                // M158: paint the ocular silhouette magenta so its real coverage is visible.
                if (project.findProperty("taczMaskDebug")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.maskDebug", "true")
                }
                // M130: re-enable the ordered stencil segments that carve the ocular
                // out of the scope body (off since M121).
                if (project.findProperty("taczScopeStencil")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.scopeStencilBody", "true")
                }
                // M103: third-person offhand / hotbar gun layer fixture (D1-2).
                if (project.findProperty("taczOffhandLayer")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.offhandLayer", "true")
                }
                // M103: put-away keep probe (D1-3) — switch to an empty slot and capture the follow-through.
                if (project.findProperty("taczKeepProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.keepProbe", "true")
                }
                // M104: workbench 3D rotating preview (D1-4) — open the smith table screen with a dev stack.
                if (project.findProperty("taczWorkbenchPreview")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.workbenchPreview", "true")
                }
                // M115: workbench recipe-classification diagnostic (counts at each filter stage).
                if (project.findProperty("taczWorkbenchDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.workbenchDiag", "true")
                }
                // M116: walk/jitter diagnostic — force movement input via KeyboardInputMixin + log bone state.
                if (project.findProperty("taczWalkProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.walkProbe", "true")
                    // M123: 无人值守计时 -> 探针跑完自动退出
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                if (project.findProperty("taczWalkDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.walkDiag", "true")
                }
                if (project.findProperty("taczWalkSprint")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.walkSprint", "true")
                }
                if (project.findProperty("taczEmptyHand")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.emptyHand", "true")
                }
                // M113: cloud/stencil A/B probe — fixed camera, sky + horizon screenshots.
                if (project.findProperty("taczCloudProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.cloudProbe", "true")
                }
                if (project.findProperty("taczNoStencil")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noStencil", "true")
                }
                if (project.findProperty("taczDevNoFov")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noFov", "true")
                }
                // M106: open the advancements screen on the tacz tab (advancement data migration).
                if (project.findProperty("taczAdvancementScreen")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.advancementScreen", "true")
                }
                // M104: override the preview zoom (model units -> GUI px) while calibrating.
                project.findProperty("taczPreviewZoom")?.toString()?.let {
                    systemProperty("tacz.dev.previewZoom", it)
                }
                // M94: override the auto-equipped gun's ammo count (default 60) to test
                // canReload with a partially-empty magazine.
                project.findProperty("taczEquipAmmo")?.let {
                    systemProperty("tacz.dev.equipAmmo", it.toString())
                }
                if (project.findProperty("taczAmmoBoxModels")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.ammoBoxModels", "true")
                }
                // M82: put a dyed pegboard in the hotbar for the item-tint pixel probe.
                if (project.findProperty("taczPegboardTint")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.pegboardTint", "true")
                }
                // M81: inject a rangefinder fixture for the impact-prediction probe.
                if (project.findProperty("taczRangefinderFixture")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.rangefinderFixture", "true")
                    systemProperty("tacz.dev.rangefinderForceHit", "true")
                }
                // M80: enlarge gun text for the TextShow pixel probe.
                if (project.findProperty("taczTextShowScale")?.toString()?.toFloatOrNull() != null) {
                    systemProperty("tacz.dev.textShowScale", project.property("taczTextShowScale").toString())
                }
                // M77: hide the flash and enlarge the smoke for the world-particle A/B.
                if (project.findProperty("taczSmokeOnly")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.fpSmokeOnly", "true")
                }
                // M117: refit-screen (Z) + camera-roll probe. Opens GunRefitScreen, cycles an
                // attachment slot, closes it, and logs the camera-animation quaternion, the
                // per-frame first-person submit count and the refit interpolation state.
                if (project.findProperty("taczRefitProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.refitProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                // M117: A/B switch for the missing hand camera-animation consumption.
                if (project.findProperty("taczNoHandCamAnim")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.noHandCamAnim", "true")
                }
                // M118: walk / sprint shake probe. Flattens the ground, then drives keyUp and
                // keySprint via KeyMapping#setDown and dumps the root-bone offset
                // (before / add / after) for every rendered frame with the view held still.
                if (project.findProperty("taczWalkProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.walkProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                }
                // M118: turn the (now default-off) walk diagnostics on without the full probe.
                if (project.findProperty("taczWalkDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.walkDiag", "true")
                }
                // M119: workbench block place/break/drop probe (3 x workbench_a, then b/c halves).
                if (project.findProperty("taczTableProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tableProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M120: third-person offhand layer A/B + scope-installed first-person gun body.
                if (project.findProperty("taczTpScopeProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.tpScopeProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M122: third-person hotbar-gun pose candidates (5 presets, screenshots).
                if (project.findProperty("taczHotbarPoseProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.hotbarPoseProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M126: refit-screen property panel (top-left numbers) evidence run.
                if (project.findProperty("taczRefitPropsProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.refitPropsProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M127: first-person gun visibility after a hotbar switch, and the crosshair.
                // M128：诊断日志已回退（根因定位完成），夹具保留用于回归验证。
                if (project.findProperty("taczGunInHandProbe")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.gunInHandProbe", "true")
                    systemProperty("tacz.dev.keepAlive", "true")
                    systemProperty("tacz.dev.autoExit", "true")
                }
                // M129 A/B: the first-person base offset. 26.3's RenderHandEvent fires
                // before the vanilla applyItemArmTransform, so the port used to add
                // translate(±0.56, -0.52, -0.72) by hand. That offset moves the whole
                // sight axis off the screen centre: hip felt right-and-far, ADS never
                // reached the reticle. Only z (along the view axis) is kept, because it
                // changes apparent size without breaking the projection centre.
                // Re-run either probe with a hand-tuned offset, e.g.
                //   -PtaczArmX=0 -PtaczArmY=0 -PtaczArmZ=0      (no offset at all)
                //   -PtaczArmX=0 -PtaczArmY=0 -PtaczArmZ=-0.36  (half the push-back)
                // Arm-offset overrides are intentionally independent of any probe:
                // they must work together with the ADS lens probe as well as the
                // stage-87 gun-in-hand probe.
                val armX = project.findProperty("taczArmX")?.toString()
                val armY = project.findProperty("taczArmY")?.toString()
                val armZ = project.findProperty("taczArmZ")?.toString()
                if (armX != null) systemProperty("tacz.dev.armX", armX)
                if (armY != null) systemProperty("tacz.dev.armY", armY)
                if (armZ != null) systemProperty("tacz.dev.armZ", armZ)
                if (armX != null || armY != null || armZ != null) {
                    systemProperty("tacz.dev.armDiag", "true")
                }
                // M150: log the first-person base translation without overriding it — used to
                // confirm that the scope ADS really lerps z back to SCOPE_ADS_Z.
                if (project.findProperty("taczArmDiag")?.toString()?.toBoolean() == true) {
                    systemProperty("tacz.dev.armDiag", "true")
                }
                // M133: suppress attachment bones by name (comma separated) to locate which
                // piece of the scope covers the lens. Dev-only forensic switch.
                project.findProperty("taczSuppressBones")?.toString()?.let {
                    systemProperty("tacz.dev.suppressBones", it)
                }
            }
            // M105: join a running dedicated server (host:port) for the online-chain probe.
            // Singleplayer shares the JVM, so the "client rebuilds its gun-pack cache from
            // the network snapshot" branch never runs there.
            val quickPlayServer = project.findProperty("taczQuickPlayServer")?.toString()?.takeIf { it.isNotBlank() }
            if (quickPlayWorld == null && quickPlayServer != null) {
                programArguments = listOf("--quickPlayMultiplayer", quickPlayServer)
                // M107: 联机探针不需要 IngameAutoEquip 的截图夹具 —— 那套夹具跑完会
                // 自己 stop()，双人测试里先到的客户端会提前掉线。
                systemProperty("tacz.dev.autoExit", "true")
                systemProperty("tacz.dev.onlineProbe", "true")
                project.findProperty("taczClientProbeRepeat")?.toString()?.toBoolean()?.let {
                    if (it) systemProperty("tacz.dev.clientProbeRepeat", "true")
                }
                project.findProperty("taczClientProbeExitTick")?.toString()?.let {
                    systemProperty("tacz.dev.clientProbeExitTick", it)
                }
            }
        }

        create("client2") {
            client()
            gameDirectory = file("run/client_b")
            val args = mutableListOf("--username", "mayday_memory")
            // M107: second online client. Two players on one dedicated server is the
            // only way to see whether per-player authoritative state (ammo, draw state,
            // gun-pack sync) stays isolated.
            val quickPlayServer2 = project.findProperty("taczQuickPlayServer")?.toString()?.takeIf { it.isNotBlank() }
            if (quickPlayServer2 != null && project.findProperty("taczClient2Probe")?.toString()?.toBoolean() == true) {
                args.addAll(listOf("--quickPlayMultiplayer", quickPlayServer2))
                systemProperty("tacz.dev.autoExit", "true")
                systemProperty("tacz.dev.onlineProbe", "true")
                project.findProperty("taczClientProbeRepeat")?.toString()?.toBoolean()?.let {
                    if (it) systemProperty("tacz.dev.clientProbeRepeat", "true")
                }
                project.findProperty("taczClientProbeExitTick")?.toString()?.let {
                    systemProperty("tacz.dev.clientProbeExitTick", it)
                }
            }
            programArguments = args
        }

        create("server") {
            server()
            gameDirectory = file("run/server")
            jvmArguments.addAll("-Xmx6G", "-Xms6G")
            // M60: 专用服务器关服后 AWT-EventQueue-0 / AWT-Shutdown 是非 daemon 线程，
            // AWTAutoShutdown 条件不满足时 DestroyJavaVM 会一直等待它们，Gradle 只能被
            // 外层 timeout 杀掉（exit 143 / BUILD FAILED），尽管服务端已完整关服。
            // headless 是专用服务器的正确语义，也避免 WToolkit 拉起原生事件循环。
            jvmArguments.add("-Djava.awt.headless=true")
            // M105: dedicated-server side of the online-chain probe (equip a gun, log the
            // recipe counts that go into the gun-pack sync, observe authoritative ammo).
            if (project.findProperty("taczOnlineProbe")?.toString()?.toBoolean() == true) {
                systemProperty("tacz.dev.onlineProbe", "true")
            }
            // Probe window in server ticks; the server keeps ticking while empty
            // (pause-when-empty-seconds=0), so leave enough time for the client to boot.
            project.findProperty("taczOnlineProbeTicks")?.let {
                systemProperty("tacz.dev.onlineProbeTicks", it.toString())
            }
            // M108: run the 26.3 gun-pack converter on <pack> right after the server starts,
            // then decode every converted advancement with the real 26.3 codec -- a file that
            // does not decode rejects the whole data pack at load time.
            project.findProperty("taczConvertProbe")?.toString()?.takeIf { it.isNotBlank() }?.let {
                systemProperty("tacz.dev.convertProbe", it)
            }
            if (project.findProperty("taczConvertProbeExit")?.toString()?.toBoolean() == true) {
                systemProperty("tacz.dev.convertProbeExit", "true")
            }
            // M110: 1.21.1 target (-PtaczConvertTarget=1211); defaults to the 26.3 target.
            project.findProperty("taczConvertTarget")?.toString()?.takeIf { it.isNotBlank() }?.let {
                systemProperty("tacz.dev.convertTarget", it)
            }
            // M108: does the converted custom_data predicate actually match a gun with
            // attachments installed? A/B against the legacy `tag` shape.
            if (project.findProperty("taczPredicateProbe")?.toString()?.toBoolean() == true) {
                systemProperty("tacz.dev.predicateProbe", "true")
            }
        }

        create("data") {
            data()
        }
    }

    mods {
        create(id) {
            sourceSet(sourceSets["main"])
        }
    }

    unitTest {
        enable()
        testedMod.set(mods[id])
    }
}

// M60: MDG 26.3 生成的 runServer 默认不转发 stdin，专用服务器收不到 `stop`，
// 只能靠外部 kill 收尾（Gradle 会记 FAILED）。显式接上标准输入，让实机冒烟能正常退出。
tasks.withType<JavaExec>().configureEach {
    if (name == "runServer") {
        standardInput = System.`in`
    }
}

repositories {
    mavenLocal()
    mavenCentral()
    maven("https://neoforged.forgecdn.net/releases")
    maven("https://jitpack.io") {
        content {
            includeGroup("com.github.rtyley")
            includeGroup("com.github.FiguraMC.luaj")
            includeGroup("com.github.mcmodderanchor")
        }
    }
    maven("https://maven.shedaniel.me")
    maven("https://maven.kosmx.dev")
    maven("https://maven.blamejared.com")
    // M10 decision: EMI compat layer permanently removed. No 26.x build exists
    // (last release 1.1.24+1.21.1, 2026-05-13); JEI 26.3 covers the same UI.
    maven("https://maven.architectury.dev") { content { includeGroup("dev.architectury") } }
    maven("https://maven.latvian.dev/releases") {
        content {
            includeGroup("dev.latvian.mods")
            includeGroup("dev.latvian.apps")
        }
    }
    exclusiveContent {
        forRepository { maven { name = "CaffeineMC"; url = uri("https://maven.caffeinemc.net/releases") } }
        filter { includeGroup("net.caffeinemc") }
    }
    exclusiveContent {
        forRepository { maven { name = "Modrinth"; url = uri("https://api.modrinth.com/maven") } }
        filter { includeGroup("maven.modrinth") }
    }
    exclusiveContent {
        forRepository { maven { name = "CurseForge"; url = uri("https://cursemaven.com") } }
        filter { includeGroup("curse.maven") }
    }
    flatDir { dir("libs") }
}

dependencies {
    // ---- Pure Java: version-independent, safe on 26.3 ----------------------
    implementation(libs.org.commonmark.commonmark)
    implementation(libs.org.apache.commons.math3)
    jarJar(libs.org.apache.commons.math3)
    implementation(libs.com.github.figuraMC.luaj.core)
    jarJar(libs.com.github.figuraMC.luaj.core)
    implementation(libs.com.github.figuraMC.luaj.jse)
    jarJar(libs.com.github.figuraMC.luaj.jse)
    implementation(libs.org.apache.bcel)
    jarJar(libs.org.apache.bcel)
    // M60: MAE (Mayday Animation Engine, MIT, pure Java) is a REAL runtime
    // dependency of the inlined SBM animation/particle layer (AnimationClock ->
    // com.maydaymemory.mae.util.LongSupplier, BedrockAnimation -> mae.basic.*).
    // M58 made it compileOnly, which compiled fine but blew up at client class
    // init with NoClassDefFoundError. Its own deps (joml / jsr305 / fastutil /
    // gson) are all supplied by Minecraft at runtime, so jarJar publishing it
    // is safe and version-independent.
    implementation(libs.com.maydaymemory.mae)
    jarJar(libs.com.maydaymemory.mae)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // ---- Restored on 26.3 (coordinates verified via maven metadata, 2026-11-08)
    implementation(libs.cloth.config.neoforge)
    compileOnly(libs.jei.common.api)
    compileOnly(libs.jei.neoforge.api)
    runtimeOnly(libs.jei.neoforge)

    // ---- 26.3 native ecosystem (compileOnly; not packaged) ----------------
    compileOnly(libs.modrinth.iris)
    compileOnly(libs.modrinth.shoulder.surfing)
    compileOnly(libs.modrinth.carry.on)
    compileOnly(libs.modrinth.sodium)

    // ---- M7 -> M58: SBM bridge CLOSED (coreRender.legacyBridge=false) ------
    // M58 inlined the remaining SimpleBedrockModel classes (164 upstream
    // sources, LGPL-3.0 provenance headers) and stripped / degraded the
    // 1.21.1-only render + compat paths. compileJava with the bridge disabled
    // is verified BUILD SUCCESSFUL / 0 errors, so this jar is needed neither
    // at compile time nor at runtime. The block stays inactive here only for
    // M6/M7 baseline diffing; NEVER re-enable for a release.
    if (project.findProperty("coreRender.legacyBridge")?.toString() == "true") {
        compileOnly(libs.bridge.simplebedrockmodel)
    }

    // ---- M6 baseline comparison only --------------------------------------
    // The five OPTIONAL integrations (playeranimator / acceleratedrendering /
    // sable / framework / controllable) were decoupled in M7 with no-op stubs.
    // To reproduce the M6 error surface instead: set compat.stubMode=false,
    // compat.legacyBridge=true, coreRender.legacyBridge=true. Never ship any
    // of these 1.21.1 jars.
    if (project.findProperty("compat.legacyBridge")?.toString() == "true") {
        compileOnly(libs.bridge.playeranimator)
        compileOnly(libs.bridge.acceleratedrendering)
        compileOnly(libs.bridge.sable)
        compileOnly(libs.bridge.framework)
        compileOnly(libs.bridge.controllable)
    }

    // ---- M10 decisions (2026-11-08, see out/decisions-3-blockers.md) ------
    // * simplebedrockmodel: DECIDED - fork/layered inline from the upstream
    //   LGPL-3.0 sources. Data/clock/particle layers first; the mesh layer is
    //   merged into the M10 two-phase render rewrite (same work surface).
    // * PlayerAnimator: DECIDED - keep the M7 no-op stub for now. The 26.3
    //   library (1.2.9) keeps the layered/API concept classes but is rewritten
    //   under com.zigythebird.playeranim*; revisit after the render layer is
    //   stable. Writing an old-package shim is NOT viable (mixin/classload).
    // * EMI: DECIDED - permanently removed (4 files deleted, no entrypoints).
    // * Iris/Shoulder Surfing 26.3 native jars are present, but their optional
    //   compat entry points are stubbed in M7 because the 26.2/26.3 render
    //   rewrite removed several referenced classes.
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
    withSourcesJar()
}

// M10: compat/emi was permanently removed (4 files deleted). The previous
// sourceSet.exclude is gone because there are no longer any EMI sources.
// Reversible via `git show <parent>:src/main/java/com/tacz/guns/compat/emi`.

// ---- M7: optional-integration stub mode -----------------------------------
// These files are the ONLY remaining sources that import third-party APIs with
// no usable 26.3 build. Their entry points are no-op stubs with identical
// public signatures (see out/compat-stubs-M7.md), so core code is untouched.
// Files are EXCLUDED, NOT DELETED: set compat.stubMode=false in
// gradle.properties (plus compat.legacyBridge=true) to compile the originals.
// The two compat mixin configs are already commented out in neoforge.mods.toml,
// so excluding their sources has no runtime effect.
if (project.findProperty("compat.stubMode")?.toString() == "true") {
    sourceSets["main"].java.exclude(
        // accelerated-rendering
        "com/tacz/guns/compat/ar/ARCompatImpl.java",
        "com/tacz/guns/compat/ar/AcceleratedBeamRenderer.java",
        "com/tacz/guns/compat/ar/BeamRenderContext.java",
        "com/tacz/guns/mixin/client/ar/**",
        // player-animation-lib (26.3 build fully renamed its packages)
        "com/tacz/guns/compat/playeranimator/animation/**",
        // sable / sable-companion
        "com/tacz/guns/compat/sable/SableClientCompat.java",
        "com/tacz/guns/compat/sable/SableCompatImpl.java",
        // iris (26.2 removed FullyBufferedMultiBufferSource)
        "com/tacz/guns/compat/iris/IrisCompatInner.java",
        "com/tacz/guns/mixin/client/iris/**",
        // shoulder-surfing (26.3 dropped Perspective / registrar).
        // M109: src/main/resources/shouldersurfing_plugin.json was deleted with it -
        // a plugin descriptor naming a class that is not in the jar is worse than no
        // descriptor: ShoulderSurfing resolves the entrypoint by name and fails on a
        // missing class. Do not re-add the json without re-adding the class.
        "com/tacz/guns/compat/shouldersurfing/ShoulderSurfingCompatInner.java",
        "com/tacz/guns/compat/shouldersurfing/ShoulderSurfingPlugin.java",
        // controllable / framework pseudo-mixin
        "com/tacz/guns/mixin/common/BindingContextMixin.java"
    )
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
    // Surfacing deprecations helps find APIs removed in the next drop.
    options.compilerArgs.add("-Xlint:deprecation")
    // javac stops at 100 errors by default. A port spanning 9 breaking drops
    // needs the FULL error list, otherwise the report is silently truncated.
    options.compilerArgs.addAll(listOf("-Xmaxerrs", "10000"))
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val properties = mapOf(
        "id" to id,
        "version" to project.version,
        "name" to project.property("mod_name") as String,
        "minecraft_version" to libs.versions.minecraft.range.get(),
        "loader_version" to libs.versions.neoforge.range.get()
    )
    filteringCharset = "UTF-8"
    inputs.properties(properties)
    filesMatching("META-INF/neoforge.mods.toml") { expand(properties) }
}
