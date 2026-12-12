package com.minehost.mobile.service

object ServerProtocol {
    const val ACTION_START = "com.minehost.mobile.action.START"
    const val ACTION_INSTALL = "com.minehost.mobile.action.INSTALL"
    const val ACTION_STOP = "com.minehost.mobile.action.STOP"
    const val ACTION_KILL = "com.minehost.mobile.action.KILL"

    const val EXTRA_LAUNCH_SPEC = "launch_spec"
    const val EXTRA_INSTALL_SPEC = "install_spec"

    const val MSG_SUBSCRIBE = 1
    const val MSG_COMMAND = 2
    const val MSG_STOP = 3
    const val MSG_KILL = 4

    const val EVT_LOG = 10
    const val EVT_STATE = 11
    const val EVT_STATS = 12
    const val EVT_PLAYERS = 13
    const val EVT_INSTALL_DONE = 14
    const val EVT_TPS = 15
    const val EVT_SNAPSHOT = 16
}
