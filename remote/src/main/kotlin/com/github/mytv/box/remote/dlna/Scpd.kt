package com.github.mytv.box.remote.dlna

/** 渲染端三项服务的描述（SCPD）。按 UPnP AV 1.0 规范列出我们实现的动作与状态变量。 */
internal object Scpd {
    private class Arg(val name: String, val out: Boolean, val variable: String)
    private class Action(val name: String, val args: List<Arg>)
    private class Var(val name: String, val type: String, val events: Boolean = false, val allowed: List<String> = emptyList(), val range: IntRange? = null)

    private fun inArg(name: String, variable: String) = Arg(name, false, variable)
    private fun outArg(name: String, variable: String) = Arg(name, true, variable)
    private val instance = inArg("InstanceID", "A_ARG_TYPE_InstanceID")

    private fun render(actions: List<Action>, vars: List<Var>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>")
        for (a in actions) {
            append("<action><name>").append(a.name).append("</name><argumentList>")
            for (arg in a.args) {
                append("<argument><name>").append(arg.name).append("</name><direction>")
                append(if (arg.out) "out" else "in").append("</direction><relatedStateVariable>")
                append(arg.variable).append("</relatedStateVariable></argument>")
            }
            append("</argumentList></action>")
        }
        append("</actionList><serviceStateTable>")
        for (v in vars) {
            append("<stateVariable sendEvents=\"").append(if (v.events) "yes" else "no").append("\"><name>").append(v.name)
            append("</name><dataType>").append(v.type).append("</dataType>")
            if (v.allowed.isNotEmpty()) {
                append("<allowedValueList>")
                v.allowed.forEach { append("<allowedValue>").append(it).append("</allowedValue>") }
                append("</allowedValueList>")
            }
            v.range?.let { append("<allowedValueRange><minimum>${it.first}</minimum><maximum>${it.last}</maximum><step>1</step></allowedValueRange>") }
            append("</stateVariable>")
        }
        append("</serviceStateTable></scpd>")
    }

    val AV_TRANSPORT: String = render(
        listOf(
            Action("SetAVTransportURI", listOf(instance, inArg("CurrentURI", "AVTransportURI"), inArg("CurrentURIMetaData", "AVTransportURIMetaData"))),
            Action("SetNextAVTransportURI", listOf(instance, inArg("NextURI", "NextAVTransportURI"), inArg("NextURIMetaData", "NextAVTransportURIMetaData"))),
            Action("GetMediaInfo", listOf(
                instance, outArg("NrTracks", "NumberOfTracks"), outArg("MediaDuration", "CurrentMediaDuration"),
                outArg("CurrentURI", "AVTransportURI"), outArg("CurrentURIMetaData", "AVTransportURIMetaData"),
                outArg("NextURI", "NextAVTransportURI"), outArg("NextURIMetaData", "NextAVTransportURIMetaData"),
                outArg("PlayMedium", "PlaybackStorageMedium"), outArg("RecordMedium", "RecordStorageMedium"),
                outArg("WriteStatus", "RecordMediumWriteStatus"),
            )),
            Action("GetTransportInfo", listOf(
                instance, outArg("CurrentTransportState", "TransportState"),
                outArg("CurrentTransportStatus", "TransportStatus"), outArg("CurrentSpeed", "TransportPlaySpeed"),
            )),
            Action("GetPositionInfo", listOf(
                instance, outArg("Track", "CurrentTrack"), outArg("TrackDuration", "CurrentTrackDuration"),
                outArg("TrackMetaData", "CurrentTrackMetaData"), outArg("TrackURI", "CurrentTrackURI"),
                outArg("RelTime", "RelativeTimePosition"), outArg("AbsTime", "AbsoluteTimePosition"),
                outArg("RelCount", "RelativeCounterPosition"), outArg("AbsCount", "AbsoluteCounterPosition"),
            )),
            Action("GetDeviceCapabilities", listOf(
                instance, outArg("PlayMedia", "PossiblePlaybackStorageMedia"),
                outArg("RecMedia", "PossibleRecordStorageMedia"), outArg("RecQualityModes", "PossibleRecordQualityModes"),
            )),
            Action("GetTransportSettings", listOf(instance, outArg("PlayMode", "CurrentPlayMode"), outArg("RecQualityMode", "CurrentRecordQualityMode"))),
            Action("Stop", listOf(instance)),
            Action("Play", listOf(instance, inArg("Speed", "TransportPlaySpeed"))),
            Action("Pause", listOf(instance)),
            Action("Seek", listOf(instance, inArg("Unit", "A_ARG_TYPE_SeekMode"), inArg("Target", "A_ARG_TYPE_SeekTarget"))),
            Action("Next", listOf(instance)),
            Action("Previous", listOf(instance)),
            Action("SetPlayMode", listOf(instance, inArg("NewPlayMode", "CurrentPlayMode"))),
            Action("GetCurrentTransportActions", listOf(instance, outArg("Actions", "CurrentTransportActions"))),
        ),
        listOf(
            Var("TransportState", "string", allowed = TransportState.entries.map { it.name }),
            Var("TransportStatus", "string", allowed = listOf("OK", "ERROR_OCCURRED")),
            Var("PlaybackStorageMedium", "string", allowed = listOf("NONE", "NETWORK", "UNKNOWN")),
            Var("RecordStorageMedium", "string", allowed = listOf("NOT_IMPLEMENTED")),
            Var("PossiblePlaybackStorageMedia", "string"),
            Var("PossibleRecordStorageMedia", "string"),
            Var("CurrentPlayMode", "string", allowed = listOf("NORMAL", "REPEAT_ONE", "REPEAT_ALL", "SHUFFLE", "SHUFFLE_NOREPEAT")),
            Var("TransportPlaySpeed", "string", allowed = listOf("1")),
            Var("RecordMediumWriteStatus", "string", allowed = listOf("NOT_IMPLEMENTED")),
            Var("CurrentRecordQualityMode", "string", allowed = listOf("NOT_IMPLEMENTED")),
            Var("PossibleRecordQualityModes", "string"),
            Var("NumberOfTracks", "ui4"),
            Var("CurrentTrack", "ui4"),
            Var("CurrentTrackDuration", "string"),
            Var("CurrentMediaDuration", "string"),
            Var("CurrentTrackMetaData", "string"),
            Var("CurrentTrackURI", "string"),
            Var("AVTransportURI", "string"),
            Var("AVTransportURIMetaData", "string"),
            Var("NextAVTransportURI", "string"),
            Var("NextAVTransportURIMetaData", "string"),
            Var("RelativeTimePosition", "string"),
            Var("AbsoluteTimePosition", "string"),
            Var("RelativeCounterPosition", "i4"),
            Var("AbsoluteCounterPosition", "i4"),
            Var("CurrentTransportActions", "string"),
            Var("LastChange", "string", events = true),
            Var("A_ARG_TYPE_SeekMode", "string", allowed = listOf("REL_TIME", "ABS_TIME")),
            Var("A_ARG_TYPE_SeekTarget", "string"),
            Var("A_ARG_TYPE_InstanceID", "ui4"),
        ),
    )

    val RENDERING_CONTROL: String = render(
        listOf(
            Action("ListPresets", listOf(instance, outArg("CurrentPresetNameList", "PresetNameList"))),
            Action("SelectPreset", listOf(instance, inArg("PresetName", "A_ARG_TYPE_PresetName"))),
            Action("GetMute", listOf(instance, inArg("Channel", "A_ARG_TYPE_Channel"), outArg("CurrentMute", "Mute"))),
            Action("SetMute", listOf(instance, inArg("Channel", "A_ARG_TYPE_Channel"), inArg("DesiredMute", "Mute"))),
            Action("GetVolume", listOf(instance, inArg("Channel", "A_ARG_TYPE_Channel"), outArg("CurrentVolume", "Volume"))),
            Action("SetVolume", listOf(instance, inArg("Channel", "A_ARG_TYPE_Channel"), inArg("DesiredVolume", "Volume"))),
        ),
        listOf(
            Var("PresetNameList", "string"),
            Var("Mute", "boolean"),
            Var("Volume", "ui2", range = 0..100),
            Var("LastChange", "string", events = true),
            Var("A_ARG_TYPE_Channel", "string", allowed = listOf("Master")),
            Var("A_ARG_TYPE_InstanceID", "ui4"),
            Var("A_ARG_TYPE_PresetName", "string", allowed = listOf("FactoryDefaults")),
        ),
    )

    val CONNECTION_MANAGER: String = render(
        listOf(
            Action("GetProtocolInfo", listOf(outArg("Source", "SourceProtocolInfo"), outArg("Sink", "SinkProtocolInfo"))),
            Action("GetCurrentConnectionIDs", listOf(outArg("ConnectionIDs", "CurrentConnectionIDs"))),
            Action("GetCurrentConnectionInfo", listOf(
                inArg("ConnectionID", "A_ARG_TYPE_ConnectionID"),
                outArg("RcsID", "A_ARG_TYPE_RcsID"), outArg("AVTransportID", "A_ARG_TYPE_AVTransportID"),
                outArg("ProtocolInfo", "A_ARG_TYPE_ProtocolInfo"), outArg("PeerConnectionManager", "A_ARG_TYPE_ConnectionManager"),
                outArg("PeerConnectionID", "A_ARG_TYPE_ConnectionID"), outArg("Direction", "A_ARG_TYPE_Direction"),
                outArg("Status", "A_ARG_TYPE_ConnectionStatus"),
            )),
        ),
        listOf(
            Var("SourceProtocolInfo", "string", events = true),
            Var("SinkProtocolInfo", "string", events = true),
            Var("CurrentConnectionIDs", "string", events = true),
            Var("A_ARG_TYPE_ConnectionStatus", "string", allowed = listOf("OK", "ContentFormatMismatch", "InsufficientBandwidth", "UnreliableChannel", "Unknown")),
            Var("A_ARG_TYPE_ConnectionManager", "string"),
            Var("A_ARG_TYPE_Direction", "string", allowed = listOf("Input", "Output")),
            Var("A_ARG_TYPE_ProtocolInfo", "string"),
            Var("A_ARG_TYPE_ConnectionID", "i4"),
            Var("A_ARG_TYPE_AVTransportID", "i4"),
            Var("A_ARG_TYPE_RcsID", "i4"),
        ),
    )
}
