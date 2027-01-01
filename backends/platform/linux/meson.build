# SPDX-FileCopyrightText: 2026 Patrick Gaskin
# SPDX-License-Identifier: GPL-3.0-or-later
#
# The host half of a C backend, for its probe and tests on a Linux development
# machine; nothing here ships. `vento_log` onto stderr (cpp/vento_log.c),
# compiled into each backend's library; how a backend becomes that library; and
# the probe body.

linux_log_c = files('cpp/vento_log.c')

# OpenSSL, nettle and GnuTLS are built by their own build systems, run by
# ports/build-upstream.py at build time with the compiler and flags of this
# build (ports/<name>/meson.build). GnuTLS and nettle are release tarballs,
# which fetch-crypto-sources.py unpacks into third_party/ when they are
# missing or not the pinned release. Both scripts are not executable, so that
# find_program runs them with the Python that runs Meson.
build_upstream_py = find_program('ports/build-upstream.py')
fetch_crypto_sources_py = find_program('../../fetch-crypto-sources.py')
upstream_cflags = get_option('c_args') + ['-O' + get_option('optimization')]
if get_option('debug')
  upstream_cflags += '-g'
endif
if get_option('b_ndebug') == 'true'
  upstream_cflags += '-DNDEBUG'
endif
upstream_cflags += '-fPIC'
upstream_cc = ' '.join(cc.cmd_array())
# A cross build names the target to each upstream's configure (its GNU triple
# for nettle and GnuTLS, a target name for OpenSSL), and nettle compiles the
# table generator it runs during its build with the build machine's compiler.
upstream_cc_for_build = upstream_cc
upstream_host = []
if meson.is_cross_build()
  upstream_cc_for_build = ' '.join(meson.get_compiler('c', native: true).cmd_array())
  upstream_host = ['--host=@0@-linux-gnu'.format(cpu)]
endif

# A backend is libvento_<name>.so, which its probe links. It carries its
# vendored static dependencies with their symbols hidden (--exclude-libs), so
# that it exports only the C API in vento/<name>.h and vento_log, and its
# references to its own exports bind to its own definitions (-Bsymbolic).
backend_link_args = ['-Wl,--exclude-libs,ALL', '-Wl,-Bsymbolic']
# The archives of OpenSSL, nettle and GnuTLS (ports/<name>/meson.build), which
# their dependencies link by path, so that ninja relinks a library after one
# is rebuilt.
backend_link_depends = []

# A probe connects, prints every callback and writes the framebuffer out:
# probe/probe.c with a module's own main in front of it.
probe_c = files('probe/probe.c')
probe_inc = include_directories('probe')
