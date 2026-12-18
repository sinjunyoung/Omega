// Vita3K emulator project
// Copyright (C) 2026 Vita3K team
//
// This program is free software; you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation; either version 2 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License along
// with this program; if not, write to the Free Software Foundation, Inc.,
// 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.

#include "libretro_game_loader.h"
#include "libretro_accounts.h"
#include "libretro_state.h"

#include "interface.h"

#include <app/functions.h>
#include <config/state.h>
#include <display/functions.h>
#include <display/state.h>
#include <emuenv/state.h>
#include <io/functions.h>
#include <io/vfs.h>
#include <kernel/state.h>
#include <modules/module_parent.h>
#include <modules/sysmem_state.h>
#include <util/fs.h>
#include <util/log.h>
#include <util/tracy.h>
#include <packages/license.h>
#include <packages/sfo.h>
#include <regmgr/functions.h>
#include <renderer/shaders.h>
#include <renderer/state.h>
#include <util/log.h>
#include <util/string_utils.h>

#include <module/load_module.h>

// Earlier builds of the core kept every title's save data in ux0/user/savedata
// and the trophies in ux0/user/trophy, with no user and no title in the path.
// A title started for the first time with the proper folders takes a copy of
// what is there, so nothing saved with those builds is lost: the old folder
// holds every title's files together and cannot be told apart, and a title
// only reads its own. The old folders are left as they are.
static void libretro_adopt_flat_user_data(EmuEnvState &emuenv) {
    const fs::path user_root = vfs::user_data_path(emuenv.vita_fs_path, "ux0/user");
    const fs::path user_path = user_root / emuenv.io.user_id;
    const auto adopt = [](const fs::path &from, const fs::path &to) {
        boost::system::error_code ec;
        if (!fs::is_directory(from, ec) || fs::is_empty(from, ec) || fs::exists(to, ec))
            return;
        fs::create_directories(to.parent_path(), ec);
        fs::copy(from, to, fs::copy_options::recursive, ec);
        if (ec)
            LOG_WARN("Could not copy {} to {}: {}", from.generic_string(), to.generic_string(), ec.message());
        else
            LOG_INFO("Copied {} to {}", from.generic_string(), to.generic_string());
    };
    adopt(user_root / "savedata", user_path / "savedata" / emuenv.io.savedata);
    adopt(user_root / "trophy", user_path / "trophy");
}

bool libretro_init_emuenv(EmuEnvState &emuenv, const Root &root_paths) {
    LOG_INFO("=== Initializing EmuEnvState (libretro) ===");

    // app::init sets up paths, renderer, and IO
    if (!app::init(emuenv, *libretro.cfg, root_paths)) {
        LOG_ERROR("app::init failed!");
        return false;
    }
    LOG_INFO("app::init succeeded");
    // The registry: upstream starts it from its GUI, which the core has not,
    // so every sceRegMgr call of a game ran on an empty one (reads found
    // nothing, writes were dropped). Its template comes with the firmware;
    // system.dreg is made from it when missing.
    regmgr::init_regmgr(emuenv.regmgr, emuenv.vita_fs_path);

    // Set the app path to the installed title_id
    emuenv.io.app_path = libretro.installed_title_id;
    emuenv.io.title_id = libretro.installed_title_id;
    emuenv.current_app_title = libretro.installed_title;
    emuenv.app_info.app_title_id = libretro.installed_title_id;
    emuenv.app_info.app_title = libretro.installed_title;

    // Read param.sfo for additional app info
    vfs::FileBuffer param_sfo;
    if (vfs::read_app_file(param_sfo, emuenv.vita_fs_path, emuenv.io.app_path, "sce_sys/param.sfo")) {
        sfo::load(emuenv.sfo_handle, param_sfo);
        sfo::SfoAppInfo app_info;
        sfo::get_param_info(app_info, param_sfo, 1);
        if (!app_info.app_version.empty())
            emuenv.app_info.app_version = app_info.app_version;
        if (!app_info.app_category.empty())
            emuenv.app_info.app_category = app_info.app_category;
        if (!app_info.app_content_id.empty())
            emuenv.io.content_id = app_info.app_content_id;
        if (!app_info.app_savedata.empty())
            emuenv.io.savedata = app_info.app_savedata;
        if (!app_info.app_addcont.empty())
            emuenv.io.addcont = app_info.app_addcont;
        LOG_INFO("param.sfo loaded: title='{}' id='{}' ver='{}' cat='{}'",
            emuenv.app_info.app_title, emuenv.app_info.app_title_id,
            emuenv.app_info.app_version, emuenv.app_info.app_category);
    } else {
        LOG_WARN("Could not read param.sfo for {}", emuenv.io.app_path);
    }

    // The user, and the title's save data and add-on content folders, which the
    // standalone sets when a user logs in and a title is picked from its list.
    // Left empty, savedata0: was ux0/user/savedata for every title - all games'
    // saves in one folder, and none where the standalone keeps them - and
    // addcont0: was ux0/addcont itself, so a title saw every other title's
    // add-on folder as an add-on of its own (lim2222).
    libretro_accounts_start(emuenv);
    if (emuenv.io.savedata.empty())
        emuenv.io.savedata = emuenv.io.title_id;
    if (emuenv.io.addcont.empty())
        emuenv.io.addcont = emuenv.io.title_id;
    libretro_adopt_flat_user_data(emuenv);

    // Load license key for FSELF decryption (NoNpDrm games)
    get_license(emuenv, emuenv.io.title_id, emuenv.io.content_id);
    LOG_INFO("License check done for {} (content_id: {})", emuenv.io.title_id, emuenv.io.content_id);

    // Initialize libraries (HLE module imports)
    init_libraries(emuenv);
    LOG_INFO("HLE libraries initialized");

    // app::late_init sets up memory, audio, NGS
    if (!app::late_init(emuenv)) {
        LOG_ERROR("app::late_init failed!");
        return false;
    }
    LOG_INFO("app::late_init succeeded (memory, audio, NGS ready)");

    return true;
}

// The title is loaded and started by Vita3K Plus's own load_app and run_app
// (interface.cpp): its thread scheduling settings, per-title file loading
// delays, patches, cheats, kernel and preload modules and taiHEN plugins are in
// them, and its game fixes count on them. What is the core's own is after them.
ExitCode libretro_load_app(int32_t &main_module_id, EmuEnvState &emuenv) {
    LOG_INFO("=== Loading app (libretro) ===");
    const ExitCode res = load_app(main_module_id, emuenv);
    if (res != Success)
        return res;

    // Set renderer app context for shader cache (if renderer exists)
    if (emuenv.renderer) {
        emuenv.renderer->set_app(emuenv.io.title_id.c_str(), emuenv.self_name.c_str());
        // The shader cache is the title's; its hash list says which renderer
        // features its shaders were built for, and reading it drops a cache
        // built for others. Upstream reads it when it starts a title (the
        // precompile, which the core does not run); without it the core took
        // shaders built without memory mapping into pipelines with it.
        renderer::get_shaders_cache_hashs(*emuenv.renderer);
    }

    return Success;
}

ExitCode libretro_run_app(EmuEnvState &emuenv, int32_t main_module_id) {
    LOG_INFO("=== Starting app (libretro) ===");
    // run_app's start_sync_thread starts nothing in the core: retro_run ticks the vblank
    return run_app(emuenv, main_module_id);
}
