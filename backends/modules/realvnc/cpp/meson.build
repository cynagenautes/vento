# SPDX-FileCopyrightText: 2026 Patrick Gaskin
# SPDX-License-Identifier: GPL-3.0-or-later
#
# The RealVNC backend's native code: libremotedesktop_realvnc.so is
# realvnc_traffic.c alone, the estimator read. It links against nothing, since
# the viewer core is already in the process and the read goes through a pointer
# from the core's own Java. It ships in the RealVNC add-on. Android only: the
# host build has nothing of this backend to test.

shared_library('remotedesktop_realvnc', 'realvnc_traffic.c',
  c_args: warning_args)
