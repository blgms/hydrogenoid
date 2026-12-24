// Hydrogenoid audio engine — desktop output lost while playing: USB interface unplugged, sound
// server restarted. The real device code (miniaudio), on a private PulseAudio server with virtual
// outputs: nothing is heard, and the sound server of the session is never touched.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
//
// Usage: h2engine_device      (needs the programs pulseaudio and pactl; exit code 77 without them)

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <functional>
#include <future>
#include <memory>
#include <string>
#include <thread>

#include "audio_device.h"
#include "engine.h"
#include "log.h"

using namespace h2;
using Clock = std::chrono::steady_clock;

static int g_failures = 0;
static int g_checks = 0;
static std::string g_dir;

static void printEngineLog() {
    int level = 0;
    std::string tag, message;
    while (popLogMessage(level, tag, message)) std::printf("    [%s] %s\n", tag.c_str(), message.c_str());
    std::fflush(stdout);
}

#define CHECK(cond, what)                                                      \
    do {                                                                       \
        ++g_checks;                                                            \
        const bool ok = (cond);                                                \
        if (!ok) ++g_failures;                                                 \
        std::printf("%s %s\n", ok ? "ok  " : "FAIL", what);                    \
        printEngineLog();                                                      \
    } while (0)

// ---------------------------------------------------------------------------
// The private sound server
// ---------------------------------------------------------------------------

static bool run(const std::string& command) { return std::system((command + " >/dev/null 2>&1").c_str()) == 0; }

static bool waitFor(double seconds, const std::function<bool()>& condition) {
    const auto end = Clock::now() + std::chrono::duration<double>(seconds);
    while (!condition()) {
        if (Clock::now() > end) return false;
        std::this_thread::sleep_for(std::chrono::milliseconds(50));
    }
    return true;
}

static bool startServer() {
    run("pulseaudio -n -F " + g_dir + "/server.pa --daemonize=yes --exit-idle-time=-1 --log-target=file:" + g_dir + "/log");
    return waitFor(5, [] { return run("pactl info"); });
}

static void stopServer() {
    run("pulseaudio --kill");
    waitFor(5, [] { return !run("pactl info"); });
}

static void plugUsb() { run("pactl load-module module-null-sink sink_name=usb sink_properties=device.description=USB"); }

static void unplugUsb() { run("pactl unload-module $(pactl list short modules | awk '/sink_name=usb/{print $1}')"); }

// Everything (socket, settings, cookie, pid file) in a temporary directory: the session has its own server.
static void isolate() {
    char path[] = "/tmp/h2-device-XXXXXX";
    if (mkdtemp(path) == nullptr) std::exit(1);
    g_dir = path;
    for (const char* name : {"HOME", "XDG_RUNTIME_DIR", "XDG_CONFIG_HOME", "PULSE_RUNTIME_PATH", "PULSE_STATE_PATH"}) {
        setenv(name, path, 1);
    }
    setenv("PULSE_SERVER", ("unix:" + g_dir + "/native").c_str(), 1);
    unsetenv("PULSE_SINK");
    std::ofstream(g_dir + "/server.pa") << "load-module module-native-protocol-unix socket=" << g_dir << "/native\n"
                                        << "load-module module-null-sink sink_name=internal sink_properties=device.description=Internal\n";
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

struct Player {
    Engine engine{48000};
    std::unique_ptr<AudioDevice> output = createAudioDevice(&engine, 256);

    // The play position only moves through the audio callback (a virtual output may ask for 2 s of sound at once).
    bool plays() {
        int moves = 0;
        double last = engine.transport().tick;
        return waitFor(6, [&] {
            const double tick = engine.transport().tick;
            if (tick != last) ++moves;
            last = tick;
            return moves >= 5;
        });
    }

    bool on(const char* name, double seconds) {
        return waitFor(seconds, [&] { return output->isRunning() && output->description().find(name) != std::string::npos; });
    }

    // stop() with a time limit: it used to wait forever for the audio thread of a lost output.
    void stop(const char* what) {
        auto stopped = std::async(std::launch::async, [this] { output->stop(); });
        const bool quick = stopped.wait_for(std::chrono::seconds(5)) == std::future_status::ready;
        CHECK(quick, what);
        if (quick) return;
        std::printf("%d checks, %d failures (stopped here: the output cannot be closed)\n", g_checks, g_failures);
        stopServer();
        std::fflush(stdout);
        std::_Exit(1);
    }
};

static void testUnplugged() {
    plugUsb();
    Player p;
    p.output->setOutputDevice("USB");
    CHECK(p.output->start(), "the chosen output opens");
    p.engine.play();
    CHECK(p.on("USB", 1) && p.plays(), "it plays");
    unplugUsb();
    CHECK(p.on("Internal", 4) && p.plays(), "unplugged: the system output takes over");
    plugUsb();
    CHECK(p.on("USB", 6) && p.plays(), "plugged in again: back to the chosen output");
    unplugUsb();
    p.stop("closed right after being unplugged");
}

static void testServerRestarted() {
    plugUsb();
    Player p;
    p.output->setOutputDevice("USB");
    CHECK(p.output->start(), "the chosen output opens");
    p.engine.play();
    CHECK(p.on("USB", 1) && p.plays(), "it plays");
    stopServer();
    CHECK(waitFor(2, [&] { return !p.output->isRunning(); }), "sound server stopped: the output is known to be lost");
    CHECK(startServer(), "the sound server starts again");
    CHECK(p.on("Internal", 6) && p.plays(), "sound server back: the system output plays");
    plugUsb();
    CHECK(p.on("USB", 6) && p.plays(), "chosen output back: it is found again");
    p.stop("closed while playing");
    unplugUsb();
}

int main() {
    if (!run("command -v pulseaudio") || !run("command -v pactl")) {
        std::printf("pulseaudio or pactl not installed: nothing tested\n");
        return 77;
    }
    isolate();
    if (!startServer()) {
        std::printf("the private sound server does not start, see %s/log\n", g_dir.c_str());
        return 1;
    }
    std::printf("--- USB output unplugged while playing\n");
    testUnplugged();
    std::printf("--- sound server restarted while playing\n");
    testServerRestarted();
    stopServer();
    run("rm -r " + g_dir);
    std::printf("%d checks, %d failures\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
