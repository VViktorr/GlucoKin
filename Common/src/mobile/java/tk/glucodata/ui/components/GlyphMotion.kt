package tk.glucodata.ui.components

// Filled and outline variants share their geometry and motion.
internal enum class GlyphMotion {
    Rows,
    Pair,
    Bars,
    Equalizer,
    Dots,
    Forward,
    Back,
    Up,
    Down,
    Rise,
    Fall,
    Exchange,
    Vertical,
    Spin,
    Ring,
    Vibrate,
    Wave,
    Draw,
    Scan,
    Pen,
    Lens,
    Blink,
    Drop,
    Lift,
    Time,
    Grow,
    Split,
    Expand,
    Reveal,
    Signal
}

internal fun motionFor(glyph: String): GlyphMotion = when (glyph) {
    "List", "ClearAll", "Tune" -> GlyphMotion.Rows
    "DragHandle", "Dns" -> GlyphMotion.Pair
    "BarChart" -> GlyphMotion.Bars
    "GraphicEq" -> GlyphMotion.Equalizer
    "MoreHoriz" -> GlyphMotion.Dots
    "ArrowForward", "ArrowRightAlt", "KeyboardArrowRight", "ChevronRight", "LastPage",
    "Send", "PlayArrow", "TrendingFlat", "FileExport", "DirectionsCar",
    "DirectionsRun" -> GlyphMotion.Forward
    "ArrowBack", "KeyboardArrowLeft", "FirstPage", "Backspace" -> GlyphMotion.Back
    "ArrowUpward", "ArrowDropUp", "ExpandLess", "Upload", "FileUpload",
    "Backup", "CloudUpload" -> GlyphMotion.Up
    "ArrowDownward", "ArrowDropDown", "ExpandMore", "Download", "FileDownload",
    "CloudDownload", "MobileArrowDown", "SystemUpdate" -> GlyphMotion.Down
    "TrendingUp", "OpenInNew", "MobileArrowUpRight" -> GlyphMotion.Rise
    "TrendingDown" -> GlyphMotion.Fall
    "SwapHoriz", "SyncAlt" -> GlyphMotion.Exchange
    "ImportExport", "UnfoldMore" -> GlyphMotion.Vertical
    "TrackChanges", "DataSaverOff", "DonutLarge", "Api", "Settings",
    "SettingsAccessibility", "SettingsBackupRestore", "Sync", "Refresh", "Autorenew",
    "RestartAlt", "Restore", "History", "Update", "Repeat",
    "Webhook", "Public", "Language" -> GlyphMotion.Spin
    "Notifications", "NotificationsActive", "AddAlert", "Alarm", "Doorbell",
    "Snooze" -> GlyphMotion.Ring
    "Vibration" -> GlyphMotion.Vibrate
    "Bluetooth", "BluetoothConnected", "BluetoothSearching", "BluetoothAudio", "Sensors",
    "Wifi", "Nfc", "Radio", "VolumeUp", "RecordVoiceOver",
    "Headphones" -> GlyphMotion.Wave
    "Check", "DoneAll", "CheckCircle", "VerifiedUser", "ShowChart",
    "Timeline", "Insights", "Analytics", "AreaChart", "EditNote",
    "PlaylistAdd", "FactCheck", "LegendToggle", "AltRoute" -> GlyphMotion.Draw
    "QrCode", "QrCodeScanner", "Fingerprint", "NetworkCheck", "CenterFocusStrong",
    "SelectAll", "Deselect", "Image", "PhotoCamera" -> GlyphMotion.Scan
    "Edit" -> GlyphMotion.Pen
    "Search" -> GlyphMotion.Lens
    "Visibility", "VisibilityOff" -> GlyphMotion.Blink
    "WaterDrop", "Bloodtype", "LocationOn", "PushPin" -> GlyphMotion.Drop
    "Medication", "Vaccines", "MusicNote", "TipsAndUpdates", "LightMode",
    "WbTwilight", "Palette", "DarkMode", "Bedtime", "Routine",
    "AutoAwesome" -> GlyphMotion.Lift
    "Timer", "Schedule", "AccessTime", "Speed", "HourglassEmpty",
    "Watch" -> GlyphMotion.Time
    "Remove", "ChangeHistory", "Functions", "Add", "AddCircle",
    "BookmarkAdd", "PersonAdd", "Close" -> GlyphMotion.Grow
    "Fullscreen", "OpenInFull", "WidthFull", "WidthNormal", "CropSquare",
    "DeveloperMode", "SettingsEthernet" -> GlyphMotion.Split
    "SpaceDashboard", "Layers", "ContentCopy", "Devices", "PictureInPicture",
    "Group", "PeopleAlt", "Share", "Hub", "Lan",
    "Link" -> GlyphMotion.Expand
    "DateRange", "Event", "EventBusy", "Delete", "DeleteForever",
    "DeleteSweep", "Save", "FolderOpen", "Storefront", "Message",
    "Sms", "Label", "Badge", "AccountCircle", "Person",
    "ChildCare", "MedicalServices", "Restaurant", "Calculate", "MonitorWeight",
    "HealthAndSafety", "Shield", "Security", "Smartphone", "PhoneAndroid",
    "ScreenLockPortrait", "Lock", "Key", "BatterySaver", "Cloud",
    "CloudQueue", "BugReport", "Science", "Straighten" -> GlyphMotion.Reveal
    "Password", "TouchApp", "RadioButtonUnchecked", "Stop", "Pause", "Warning",
    "WarningAmber", "Error", "Info", "Help", "NewReleases",
    "FlashOn", "FlashOff", "BluetoothDisabled", "AlarmOff", "NotificationsPaused",
    "VolumeOff", "SignalWifiOff", "LinkOff", "KeyOff", "Block",
    "DoNotDisturbOn" -> GlyphMotion.Signal
    else -> GlyphMotion.Reveal
}
