# SPDX-FileCopyrightText: 2026 Patrick Gaskin
# SPDX-License-Identifier: GPL-3.0-or-later
#
# The C backends selected by the `backends` option, and the libraries each one
# needs, in dependency order: the platform half (platform/<os>/meson.build),
# the ports, then the modules (modules/<name>/cpp/meson.build), each of which
# makes its own library.

backends = get_option('backends')

vento_inc = include_directories('api/include')

if android
  subdir('platform/android')
else
  subdir('platform/linux')
endif

vnc = 'libvnc' in backends or 'tigervnc' in backends

# TLS: GnuTLS for both VNC clients (and nettle under it, which TigerVNC also
# calls for its RSA-AES security types), OpenSSL for FreeRDP. Android compiles
# the sources with configure's answers committed; the host build runs
# upstream's own build at build time.
if android
  crypto_ports = 'platform/android/ports/'
else
  crypto_ports = 'platform/linux/ports/'
endif
if vnc
  subdir(crypto_ports / 'nettle')
  subdir(crypto_ports / 'gnutls')
endif
if 'freerdp' in backends
  subdir(crypto_ports / 'openssl')
endif

# libjpeg-turbo, for both VNC clients' Tight encoding.
if vnc
  subdir('ports/libjpeg-turbo')
endif

if 'libvnc' in backends
  subdir('ports/libvncserver')
  subdir('modules/libvnc/cpp')
endif
if 'tigervnc' in backends
  subdir('ports/pixman')
  subdir('ports/tigervnc')
  subdir('modules/tigervnc/cpp')
endif
if 'freerdp' in backends
  subdir('ports/freerdp')
  subdir('modules/freerdp/cpp')
endif
if android and 'realvnc' in backends
  subdir('modules/realvnc/cpp')
endif
