package com.xiaoboluo.d2r;

import android.content.SharedPreferences;
import android.system.ErrnoException;
import android.system.Os;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

// [DOOM] DOOM 2016's own gear sections and their order, on the shared gear (frontend-common GearSettings / GearPages, docs/FRONTEND_UNIFIED.md
// "Gear"). This file belongs to the DOOM port (dm/android/app/src/main/java/com/xiaoboluo/d2r/DoomGear.java), not to frontend-common: the sync
// never touches it. DmActivity.gearSections returns sections(this, g). The dialog is the one DmActivity.showDoomSettings built before the
// move (BUGS_AND_FIXES 2.44, parity table frontend-common/migration/doom-parity.md: same rows, order, prefs, environment, live calls in the same
// order, texts from DOOM's own resources - GearHost.gearUsesPortResources); the generic rows are GearPages', the DOOM rows are here:
//   dynamic resolution  the game's rs_enable, read now and written live (nativeGetDrs / nativeSetDrs, hle_doom_drs.c; saved in the game profile,
//                       not here) + [r6] its target fps (pref drs_fps, DM_DOOM_DRS_FPS, live nativeSetDrsFps), shown while ticked
//   light mode          [r6] the game's Switch handheld quality preset (pref light, DM_DOOM_LIGHT, live nativeSetLight; the pause menu's mode row)
//   aspect ratio        [4:3] auto / 16:9 / 4:3 (pref aspect, DM_DOOM_ASPECT + DM_DOOM_WIDE; auto <-> 16:9 live with DM_DOOM_WIDE_LIVE=1)
//   aim assist          issue #31 (2.40): the game's Aim Assist / Motion Aiming / gyro sensitivity (live, the game profile keeps them) + our
//                       DM_AA_STRENGTH (hle_hid.c; 0 = the game's weak MP-method assist)
//   game folder         GameFolder (issue #11): the folder this run uses and "Choose…"
//   updates             2.41: GearPages.updates (status line + "Check for new versions at start"; "Check for updates" is the pause menu's row)
//   safe mode           2.57: GearPages.safeMode after the driver (Mali / PowerVR only: off / auto / on, DM_SAFE_MODE; SafeMode.java)
//   diagnostics         -PdmDiag=1 environment (no row)
//   live                no row: the Save's live calls in the order the old dialog made them (see live())
// New DOOM rows go here as further sections, in the list below where they belong.
final class DoomGear {
    private DoomGear() {}
    static final float[] RES_FRACTIONS = {1.0f, 0.85f, 0.75f, 0.67f};
    static final String[] RES_LABELS = {"100% (720p)", "85% (612p)", "75% (540p)", "67% (480p)"};
    // Frame rate limit (issue #36): 40 / 45 on top of the shared 30 / 60 / 90 / 120, each shown only where the display has a mode for it
    // (40: 120 Hz, 45: 90 / 180 Hz; GearDisplay.needsMode). The game's adaptive tick follows (DM_DOOM_TICK_MAX = the limit).
    static final int[] FPS_LIMITS = {30, 40, 45, 60, 90, 120};
    static final int FPS_UNEVEN = 45;   // without a 90 / 180 Hz mode: "45 (uneven)", the pacer presents at 45 and a 60 Hz screen shows 1-1-2
    static final int[] DRS_FPS = {30, 45, 60};   // [r6] dynamic resolution target: rs_dropMilliseconds = 1000 / fps (hle_doom_drs.c)
    static final int DRS_FPS_DEFAULT = 60;
    static final float[] AA_STRENGTHS = {0f, 0.5f, 1.0f, 1.5f, 2.0f};
    static final String[] AA_LABELS = {null /* gear_aa_switch */, "0.5", "1", "1.5", "2"};
    static final String[] LANG_CODES = {"", "ru", "en-US"};
    static final String[] LANG_LABELS = {null /* gear_lang_system */, "Русский", "English"};   // game languages keep their own names
    // [4:3] Aspect ratio (next launch; hle_args.c DM_DOOM_ASPECT, BUGS_AND_FIXES 2.20): 0 = auto (the screen's: wider -> Hor+ W x 720,
    // narrower -> down to 960x720), 1 = 16:9 (the original 1280x720), 2 = 4:3 (960x720). Replaces the "wide" checkbox: wide=false -> 16:9.
    static final String[] ASPECT_ENV = {"auto", "16:9", "4:3"};
    static int aspectPref(SharedPreferences p) {
        if (!p.contains("aspect")) {   // migrate the old checkbox once
            int a = p.getBoolean("wide", true) ? 0 : 1;
            p.edit().putInt("aspect", a).remove("wide").apply();
            return a;
        }
        return Math.min(Math.max(0, p.getInt("aspect", 0)), ASPECT_ENV.length - 1);
    }

    // The dialog, top to bottom (and the start environment in the same order)
    static List<GearSettings.Section> sections(DmActivity a, GearSettings g) {
        Drs drs = new Drs(a); Light light = new Light(a); Aspect aspect = new Aspect(a); AimAssist aim = new AimAssist(a);
        List<GearSettings.Section> l = new ArrayList<>();
        l.add(bcMode());
        l.add(diag());
        l.add(drs);
        l.add(GearPages.renderScale(RES_FRACTIONS, RES_LABELS, "DM_DOOM_RES", g.str(R.string.gear_res_drs_note)));
        l.add(light);
        l.add(GearPages.sharpen());
        l.add(new Upscaler());   // [2.74 / #63] off / GSR / FSR 1 / SGSR 2 / SGSR 2 with 3D at 75 %
        l.add(GearPages.fpsLimit(FPS_LIMITS, GearDisplay.FPS_LIMIT_DEFAULT, FPS_UNEVEN, "DM_DOOM_TICK_MAX"));   // + 40 / 45 (issue #36)   // the game's adaptive tick (hle_args.c) at the same value: game time stays real time
        l.add(aspect);
        if (a.drivers() != null) l.add(GearPages.driver(a.drivers()));
        l.add(new GpuFloor());   // [gpu-floor] #63: opt-in GPU clock floor on Adreno (off by default, DM_GPU_FLOOR)
        l.add(GearPages.safeMode(a));   // [safe-mode] 2.57: off / auto / on on Mali / PowerVR only (no row elsewhere); DM_SAFE_MODE
        l.add(GearPages.gameLanguage(LANG_CODES, LANG_LABELS, true));
        l.add(aim);   // issue #31: the game's aim assist, our aim assist strength, the game's motion aiming / gyro sensitivity
        l.add(GearPages.rumble());
        l.add(GearPages.look(null));
        l.add(GearPages.deadzone());
        l.add(GearPages.fpsCounter());
        l.add(GearPages.gearButton());
        l.add(GearPages.padControls());
        l.add(folder(a));
        // the Save's live calls in the old dialog's order (its toasts and boot.log lines come in that order): DRS target + light mode (while the
        // library is loaded), the updates' "check at start" (GearPages.updates.after), then dynamic resolution, the game's controller settings,
        // the aspect ratio. The two row-less sections around the updates rows run them; the sections' own after() stay empty.
        l.add(live(s -> { if (a.libraryLoaded()) { drs.liveFps(); light.live(s); } }));
        l.add(GearPages.updates(a.updateNotice()));   // 2.41
        l.add(live(s -> { drs.live(s); aim.live(s); aspect.live(s); }));
        return l;
    }
    static GearSettings.Section live(java.util.function.Consumer<GearSettings> calls) {
        return new GearSettings.Section() {
            public void build(GearSettings g, LinearLayout box) {}
            public void after(GearSettings g) { calls.accept(g); }
        };
    }

    // ---- dynamic resolution: the game's rs_enable (the Video menu's "Dynamic Resolution" is the same state) + [r6] its target fps
    static final class Drs implements GearSettings.Section {
        final DmActivity a; int was = -1; CheckBox drs; RadioGroup fps;
        Drs(DmActivity a) { this.a = a; }
        public void build(GearSettings g, LinearLayout box) {
            SharedPreferences p = g.gamePrefs();
            int now = -1; try { if (a.libraryLoaded()) now = DmActivity.nativeGetDrs(); } catch (Throwable t) { android.util.Log.e("dm", "nativeGetDrs: " + t); }
            was = now;
            drs = new CheckBox(g.a);
            if (now >= 0) { drs.setText(g.when(g.str(R.string.gear_drs), true)); drs.setChecked(now == 1); }
            else { drs.setText(g.str(R.string.gear_drs_unknown)); drs.setEnabled(false); }
            box.addView(drs);
            TextView fpsH = g.heading(box, g.whenKey("gear_drs_target", true));
            String[] labels = new String[DRS_FPS.length]; for (int i = 0; i < DRS_FPS.length; i++) labels[i] = String.valueOf(DRS_FPS[i]);
            fps = g.radios(box, labels, GearSettings.indexOf(DRS_FPS, p.getInt("drs_fps", DRS_FPS_DEFAULT), DRS_FPS.length - 1), true);
            Runnable show = () -> { int v = drs.isChecked() ? View.VISIBLE : View.GONE; fpsH.setVisibility(v); fps.setVisibility(v); };
            show.run(); drs.setOnCheckedChangeListener((b, c) -> show.run());
        }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) { game.putInt("drs_fps", DRS_FPS[GearSettings.picked(fps)]); }
        void liveFps() { try { DmActivity.nativeSetDrsFps(DRS_FPS[GearSettings.picked(fps)]); } catch (Throwable t) { android.util.Log.e("dm", "nativeSetDrsFps: " + t); } }
        void live(GearSettings g) {
            if (was < 0 || drs.isChecked() == (was == 1)) return;
            boolean ok = false;
            try { ok = DmActivity.nativeSetDrs(drs.isChecked()); } catch (Throwable t) { android.util.Log.e("dm", "nativeSetDrs: " + t); }
            if (!ok) g.toast(g.str(R.string.toast_drs_failed), true);
        }
        public void env(GearSettings g) throws ErrnoException {
            SharedPreferences p = g.gamePrefs();
            if (p.contains("drs")) p.edit().remove("drs").apply();   // dynamic resolution is the game's own setting now; the old gear pref is dropped
            Os.setenv("DM_DOOM_DRS_FPS", String.valueOf(p.getInt("drs_fps", DRS_FPS_DEFAULT)), true);   // used only while DRS is on
        }
    }
    // ---- [r6] light mode (off: unset = the game is not touched); live through nativeSetLight, also at the next start
    static final class Light implements GearSettings.Section {
        final DmActivity a; boolean was; CheckBox c;
        Light(DmActivity a) { this.a = a; }
        public void build(GearSettings g, LinearLayout box) { was = g.gamePrefs().getBoolean("light", false); c = g.check(box, g.when(g.str(R.string.gear_light), true), was); }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) { game.putBoolean("light", c.isChecked()); }
        void live(GearSettings g) {
            if (c.isChecked() == was) return;
            boolean ok = false;
            try { ok = DmActivity.nativeSetLight(c.isChecked()); } catch (Throwable t) { android.util.Log.e("dm", "nativeSetLight: " + t); }
            if (!ok) g.toast(g.str(R.string.toast_light_failed), true);
        }
        public void env(GearSettings g) throws ErrnoException { if (g.gamePrefs().getBoolean("light", false)) Os.setenv("DM_DOOM_LIGHT", "1", true); else Os.unsetenv("DM_DOOM_LIGHT"); }
    }
    // ---- [2.74 / #63] upscale to the screen resolution: one choice (they exclude each other), applied at the next launch. Pref "upscaler":
    //   0 off                          nothing set: the presenter shows the game's output as before
    //   4 GSR (1-pass, faster)         DM_GFX_UPSCALE=gsr (vulkan_present.cpp: swapchain at the window size + 1-pass GSR + in-pass RCAS)
    //   1 FSR 1 (2-pass, sharper)      DM_GFX_UPSCALE=fsr (vulkan_present.cpp: swapchain at the window size + FSR 1 EASU + optional RCAS pass)
    //   2 SGSR 2 (experimental)        + DM_GFX_TU=sgsr2, DM_GFX_TU_INPUT=full (xbg_tu.h: the temporal upscaler replaces the game's TAA and FSR 1
    //                                  in 3D frames; DM_GFX_UPSCALE=fsr stays set: it sizes the swapchain and FSR 1 shows menus / videos)
    //   3 SGSR 2 with 3D at 75 %       the same with DM_GFX_TU_INPUT=reduced (hle_args.c: 3D render fraction at most 75 %, i.e. DM_DOOM_RES;
    //                                  a lower "3D resolution" above is kept; with dynamic resolution on, the game's DRS decides)
    // Pref values 0..3 stay unchanged for existing installs; GSR takes value 4 and sits between Off and FSR 1 in the radio list.
    // The old checkbox pref "upscale" (true = spatial upscale) is taken over once and kept in step, so an older build still finds its value.
    static final int UPSCALER_OFF = 0, UPSCALER_FSR = 1, UPSCALER_SGSR2 = 2, UPSCALER_SGSR2_LOW = 3, UPSCALER_GSR = 4;
    static final int[] UPSCALER_ORDER = {UPSCALER_OFF, UPSCALER_GSR, UPSCALER_FSR, UPSCALER_SGSR2, UPSCALER_SGSR2_LOW};
    static int upscalerPref(SharedPreferences p) {
        if (!p.contains("upscaler")) {   // migrate the old upscale checkbox once
            int u = p.getBoolean("upscale", false) ? UPSCALER_FSR : UPSCALER_OFF;
            p.edit().putInt("upscaler", u).apply();
            return u;
        }
        int v = p.getInt("upscaler", UPSCALER_OFF);
        for (int ok : UPSCALER_ORDER) if (v == ok) return v;
        return UPSCALER_OFF;
    }
    static int upscalerIndex(int pref) {
        for (int i = 0; i < UPSCALER_ORDER.length; i++) if (UPSCALER_ORDER[i] == pref) return i;
        return 0;
    }
    static String[] upscalerLabels(android.content.Context c) {
        return new String[] {
            c.getString(R.string.gear_off),
            c.getString(R.string.gear_upscaler_gsr),
            c.getString(R.string.gear_upscaler_fsr),
            c.getString(R.string.gear_upscaler_sgsr2),
            c.getString(R.string.gear_upscaler_sgsr2_low),
        };
    }
    static final class Upscaler implements GearSettings.Section {
        RadioGroup r;
        public void build(GearSettings g, LinearLayout box) {
            g.heading(box, g.whenKey("gear_upscaler", false));
            r = g.radios(box, upscalerLabels(g.a), upscalerIndex(upscalerPref(g.gamePrefs())), false);
            g.text(box, g.str(R.string.gear_upscaler_note));
        }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) {
            int idx = GearSettings.picked(r);
            int v = idx >= 0 && idx < UPSCALER_ORDER.length ? UPSCALER_ORDER[idx] : UPSCALER_OFF;
            game.putInt("upscaler", v); game.putBoolean("upscale", v == UPSCALER_FSR || v == UPSCALER_GSR);
        }
        public void env(GearSettings g) throws ErrnoException {
            int v = upscalerPref(g.gamePrefs());
            if (v == UPSCALER_GSR) Os.setenv("DM_GFX_UPSCALE", "gsr", true);
            else if (v != UPSCALER_OFF) Os.setenv("DM_GFX_UPSCALE", "fsr", true);
            else Os.unsetenv("DM_GFX_UPSCALE");
            if (v == UPSCALER_SGSR2 || v == UPSCALER_SGSR2_LOW) {
                Os.setenv("DM_GFX_TU", "sgsr2", true);
                Os.setenv("DM_GFX_TU_INPUT", v == UPSCALER_SGSR2_LOW ? "reduced" : "full", true);
            } else {
                Os.unsetenv("DM_GFX_TU"); Os.unsetenv("DM_GFX_TU_INPUT");
            }
        }
    }
    // ---- [gpu-floor] issue #63: opt-in GPU clock floor on Adreno (gpu_floor.c DM_GPU_FLOOR=auto|0; off by default)
    static final class GpuFloor implements GearSettings.Section {
        CheckBox c;
        private static boolean adreno() { return "adreno".equals(VkDrivers.phoneFamily()); }
        public void build(GearSettings g, LinearLayout box) {
            if (!adreno()) return;
            c = g.check(box, g.when(g.str(R.string.gear_gpu_floor), false), g.gamePrefs().getBoolean("gpu_floor", false));
            g.text(box, g.str(R.string.gear_gpu_floor_note));
        }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) {
            if (c != null) game.putBoolean("gpu_floor", c.isChecked());
        }
        public void env(GearSettings g) throws ErrnoException {
            boolean on = adreno() && g.gamePrefs().getBoolean("gpu_floor", false);
            Os.setenv("DM_GPU_FLOOR", on ? "auto" : "0", true);
        }
    }
    // ---- [4:3] aspect ratio; BUGS_AND_FIXES 2.12: native answers whether it switched live (needs DM_DOOM_WIDE_LIVE=1); only auto <-> 16:9 on a
    // screen wider than 16:9 (a presenter crop); 4:3 needs a restart. DM_DOOM_WIDE mirrors it for the presenter's old crop rule and older tools.
    static final class Aspect implements GearSettings.Section {
        final DmActivity a; int was; RadioGroup r;
        Aspect(DmActivity a) { this.a = a; }
        public void build(GearSettings g, LinearLayout box) {
            g.heading(box, g.whenKey("gear_aspect", false));
            was = aspectPref(g.gamePrefs());
            r = g.radios(box, new String[] {g.s("gear_aspect_auto"), "16:9", "4:3"}, was, true);
            g.text(box, g.s("gear_aspect_note"));
        }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) { game.putInt("aspect", GearSettings.picked(r)); }
        void live(GearSettings g) {
            int pick = GearSettings.picked(r); if (pick == was) return;
            boolean live = false;
            if (pick != 2 && was != 2) try { live = a.libraryLoaded() && DmActivity.nativeWideLive(pick == 0); } catch (Throwable t) { android.util.Log.e("dm", "nativeWideLive: " + t); }
            g.toast(g.s(live ? "toast_wide_now" : "toast_wide_next"), false);
        }
        public void env(GearSettings g) throws ErrnoException {
            int asp = aspectPref(g.gamePrefs());
            Os.setenv("DM_DOOM_ASPECT", ASPECT_ENV[asp], true);
            Os.setenv("DM_DOOM_WIDE", asp == 0 ? "1" : "0", true);
        }
    }
    // ---- issue #31 (2.40): the game's own Aim Assist / Motion Aiming / motion sensitivity (its controller settings menu, hle_doom_settings.c),
    // read now from the game and written live through its setters on Save; not kept in our preferences (the game profile keeps them); only what
    // was changed in this dialog goes to the game (a change made in the game menu stays). Between them our aim assist strength (hle_hid.c
    // DM_AA_STRENGTH: the game's single-player assist scaled; 0 = the game's weak MP-method assist).
    static final class AimAssist implements GearSettings.Section {
        final DmActivity a; RadioGroup r; final int[] was = {-1, -1, -1}; CheckBox aaMenu, motionAim; android.widget.SeekBar gyroS;
        AimAssist(DmActivity a) { this.a = a; }
        public void build(GearSettings g, LinearLayout box) {
            for (int i = 0; i < 3; i++) { was[i] = -1; try { if (a.libraryLoaded()) was[i] = DmActivity.nativeGetGameSetting(i); } catch (Throwable t) { android.util.Log.e("dm", "nativeGetGameSetting: " + t); } }
            aaMenu = gameBox(g, box, R.string.gear_aa_menu, was[DmActivity.GS_AIM_ASSIST]);
            g.heading(box, g.whenKey("gear_aa", false));
            String[] l = AA_LABELS.clone(); l[0] = g.s("gear_aa_switch");
            r = g.radios(box, l, GearSettings.nearest(AA_STRENGTHS, g.gamePrefs().getFloat("aa", 1.0f)), true);
            motionAim = gameBox(g, box, R.string.gear_motion_aim, was[DmActivity.GS_MOTION_AIM]);
            // the game's slider: 0..100 in steps of 1 (joy_sixAxisGlobalScale = value x 0.6)
            final TextView gyroT = new TextView(g.a); box.addView(gyroT);
            gyroS = new android.widget.SeekBar(g.a); gyroS.setMax(100); box.addView(gyroS);
            int gs = was[DmActivity.GS_GYRO_SENS];
            if (gs >= 0) {
                gyroS.setProgress(gs); gyroT.setText(g.str(R.string.gear_gyro_sens_fmt, g.when(g.str(R.string.gear_gyro_sens), true), gs));
                gyroS.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(android.widget.SeekBar sb, int v, boolean user) { gyroT.setText(g.str(R.string.gear_gyro_sens_fmt, g.when(g.str(R.string.gear_gyro_sens), true), v)); }
                    public void onStartTrackingTouch(android.widget.SeekBar sb) {}
                    public void onStopTrackingTouch(android.widget.SeekBar sb) {}
                });
            } else { gyroT.setText(g.str(R.string.gear_game_unknown_fmt, g.str(R.string.gear_gyro_sens))); gyroS.setEnabled(false); }
            g.text(box, g.str(R.string.gear_game_settings_note));
        }
        CheckBox gameBox(GearSettings g, LinearLayout box, int label, int now) {
            CheckBox c = new CheckBox(g.a);
            if (now >= 0) { c.setText(g.when(g.str(label), true)); c.setChecked(now == 1); }
            else { c.setText(g.str(R.string.gear_game_unknown_fmt, g.str(label))); c.setEnabled(false); }
            box.addView(c); return c;
        }
        public void save(GearSettings g, SharedPreferences.Editor game, SharedPreferences.Editor pad) { game.putFloat("aa", AA_STRENGTHS[GearSettings.picked(r)]); }
        void live(GearSettings g) {
            int[] now = {motionAim.isChecked() ? 1 : 0, gyroS.getProgress(), aaMenu.isChecked() ? 1 : 0};   // GS_MOTION_AIM, GS_GYRO_SENS, GS_AIM_ASSIST
            boolean failed = false;
            for (int i = 0; i < 3; i++) if (was[i] >= 0 && now[i] != was[i]) {
                boolean ok = false;
                try { ok = DmActivity.nativeSetGameSetting(i, now[i]); } catch (Throwable t) { android.util.Log.e("dm", "nativeSetGameSetting: " + t); }
                failed |= !ok;
            }
            if (failed) g.toast(g.str(R.string.toast_game_setting_failed), true);
        }
        public void env(GearSettings g) throws ErrnoException { Os.setenv("DM_AA_STRENGTH", String.valueOf(g.gamePrefs().getFloat("aa", 1.0f)), true); }
    }
    // ---- issue #11: the game folder this run uses, and "Choose…" (the chooser saves at once; the running game keeps its folder)
    static GearSettings.Section folder(DmActivity a) {
        return new GearSettings.Section() {
            public void build(GearSettings g, LinearLayout box) {
                g.heading(box, g.when(g.str(R.string.gear_folder), false));
                TextView t = g.text(box, a.folderLine());
                Button b = g.button(box, g.str(R.string.folder_choose));
                b.setOnClickListener(v -> a.showFolderDialog(() -> t.setText(a.folderLine())));
            }
        };
    }
    // ---- the diagnostics APK (-PdmDiag=1, for testers who cannot edit dm/env): per-pass GPU timestamps (NVN GPASS) and the whole NVN PERF block
    // in boot.log; dm/env still wins (not overwritten). DM_LOG_TIME=1: every boot.log line starts with the wall-clock time it was written
    // (jni_android.c log_file_line); DM_GFX_PERF_SAMPLE=4: the NVN PERF parts timed every frame (windows of 60). No row.
    // ---- [DOOM] issue 45: the pause menu's "BC textures" test row (DmActivity.portRow) and the texture diagnostics of an Xclipse phone. No row here.
    // bc_decoded: DM_GFX_NATIVE_BC=0 (xbg_game.cpp: BC textures decoded / ASTC overlay instead of native blocks; a gfx-native-bc marker and dm/env
    // still win). With the row: DM_GFX_VT_DIAG=1 (one NVN VT feedback line per 300 write-backs), DM_GFX_TEX_DIAG=1 (BC format features, the first
    // native-BC partial uploads region by region) and DM_LOG_TIME=1, all only where nothing set them.
    // Test builds only: -PdmBcRow=1 (every GPU) or -PdmBcRow=xclipse (Xclipse phones). A normal APK has no row, so it also ignores a choice
    // saved by a test build (there would be no way to switch it back).
    static boolean bcTest() { return BuildConfig.DM_BC_ROW || BuildConfig.DM_BC_ROW_XCLIPSE && "xclipse".equals(VkDrivers.phoneFamily()); }
    // [DOOM] issue 45, 0.5.5-test1: the pause menu's red "RADV test" row (DmActivity.portRow) picks one of these, saved as doom_graphics
    // "radv_test", applied at the next start (the driver reads its switches when it loads; the UBO alignment is fixed at device creation).
    // 1-3: RADV-Xclipse README "Runtime switches"; 4: ours (xbg_game.cpp DM_GFX_UBO_ALIGN, Samsung's driver reports 16, RADV 4); 5: all four.
    static final String[][][] RADV_TEST_ENV = {
        {},
        {{"RADV_XCLIPSE_MTYPE", "3"}},
        {{"RADV_XCLIPSE_DCC", "0"}},
        {{"RADV_XCLIPSE_TFQ", "0"}},
        {{"DM_GFX_UBO_ALIGN", "16"}},
        {{"RADV_XCLIPSE_MTYPE", "3"}, {"RADV_XCLIPSE_DCC", "0"}, {"RADV_XCLIPSE_TFQ", "0"}, {"DM_GFX_UBO_ALIGN", "16"}},
    };
    static final String[] RADV_TEST_NAME = {"off", "MTYPE=3", "DCC=0", "TFQ=0", "UBO 16", "all 1-4"};
    static int radvTest(SharedPreferences p) { int v = p.getInt("radv_test", 0); return v < 0 || v >= RADV_TEST_ENV.length ? 0 : v; }
    static GearSettings.Section bcMode() {
        return new GearSettings.Section() {
            public void build(GearSettings g, LinearLayout box) {}
            public void env(GearSettings g) throws ErrnoException {
                if (!bcTest()) return;
                // 0.5.4-test1's "BC textures" choice (bc_decoded) is no longer applied: both ways showed the same smears (BUGS_AND_FIXES 2.68).
                int v = radvTest(g.gamePrefs());
                Os.setenv("DM_RADV_TEST", String.valueOf(v), true);
                for (String[] e : RADV_TEST_ENV[v]) Os.setenv(e[0], e[1], false);   // dm/env still wins
                Os.setenv("DM_GFX_VT_DIAG", "1", false); Os.setenv("DM_GFX_TEX_DIAG", "1", false); Os.setenv("DM_LOG_TIME", "1", false);
                android.util.Log.i("dm", "[java] RADV test variant " + v + ", gpu family " + VkDrivers.phoneFamily());
            }
        };
    }
    static GearSettings.Section diag() {
        return new GearSettings.Section() {
            public void build(GearSettings g, LinearLayout box) {}
            public void env(GearSettings g) throws ErrnoException {
                if (!BuildConfig.DM_DIAG) return;
                Os.setenv("DM_GFX_PASS_PROF", "1", false); Os.setenv("DM_GFX_PERF_VERBOSE", "1", false);
                Os.setenv("DM_LOG_TIME", "1", false); Os.setenv("DM_GFX_PERF_SAMPLE", "4", false);
                if (!BuildConfig.DM_DIAG_TU_DEBUG.isEmpty()) Os.setenv("TU_DEBUG", BuildConfig.DM_DIAG_TU_DEBUG, true);   // vk_driver.c keeps a set TU_DEBUG
            }
        };
    }
}
