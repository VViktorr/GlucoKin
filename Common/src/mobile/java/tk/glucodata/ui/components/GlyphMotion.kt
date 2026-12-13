package tk.glucodata.ui.components

// Filled and outline variants share their geometry and motion.
internal enum class GlyphMotion {
    Custom,
    Tray,
    Cloud,
    Phone,
    Page,
    External,
    Hands,
    Gauge,
    Lid,
    Diagonal,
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
    "Restaurant", "Pause", "SpaceDashboard", "Tune", "ShowChart",
    "Share", "LightMode", "Key", "Lock", "History" -> GlyphMotion.Custom
    "Download", "FileDownload", "Upload", "FileUpload" -> GlyphMotion.Tray
    "CloudUpload", "CloudDownload", "Backup" -> GlyphMotion.Cloud
    "MobileArrowDown", "MobileArrowUpRight", "SystemUpdate" -> GlyphMotion.Phone
    "FirstPage", "LastPage" -> GlyphMotion.Page
    "FileExport", "OpenInNew" -> GlyphMotion.External
    "AccessTime", "Schedule" -> GlyphMotion.Hands
    "Speed" -> GlyphMotion.Gauge
    "Delete" -> GlyphMotion.Lid
    "OpenInFull" -> GlyphMotion.Diagonal
    "List", "ClearAll" -> GlyphMotion.Rows
    "DragHandle", "Dns" -> GlyphMotion.Pair
    "BarChart" -> GlyphMotion.Bars
    "GraphicEq" -> GlyphMotion.Equalizer
    "MoreHoriz" -> GlyphMotion.Dots
    "ArrowForward", "ArrowRightAlt", "KeyboardArrowRight", "ChevronRight",
    "Send", "PlayArrow", "TrendingFlat", "DirectionsCar",
    "DirectionsRun" -> GlyphMotion.Forward
    "ArrowBack", "KeyboardArrowLeft", "Backspace" -> GlyphMotion.Back
    "ArrowUpward", "ArrowDropUp", "ExpandLess" -> GlyphMotion.Up
    "ArrowDownward", "ArrowDropDown", "ExpandMore" -> GlyphMotion.Down
    "TrendingUp" -> GlyphMotion.Rise
    "TrendingDown" -> GlyphMotion.Fall
    "SwapHoriz", "SyncAlt" -> GlyphMotion.Exchange
    "ImportExport", "UnfoldMore" -> GlyphMotion.Vertical
    "TrackChanges", "DataSaverOff", "DonutLarge", "Api", "Settings",
    "SettingsAccessibility", "SettingsBackupRestore", "Sync", "Refresh", "Autorenew",
    "RestartAlt", "Restore", "Update", "Repeat",
    "Webhook", "Public", "Language" -> GlyphMotion.Spin
    "Notifications", "NotificationsActive", "AddAlert", "Alarm", "Doorbell",
    "Snooze" -> GlyphMotion.Ring
    "Vibration" -> GlyphMotion.Vibrate
    "Bluetooth", "BluetoothConnected", "BluetoothSearching", "BluetoothAudio", "Sensors",
    "Wifi", "Nfc", "Radio", "VolumeUp", "RecordVoiceOver",
    "Headphones" -> GlyphMotion.Wave
    "Check", "DoneAll", "CheckCircle", "VerifiedUser",
    "Timeline", "Insights", "Analytics", "AreaChart", "EditNote",
    "PlaylistAdd", "FactCheck", "LegendToggle", "AltRoute" -> GlyphMotion.Draw
    "QrCode", "QrCodeScanner", "Fingerprint", "NetworkCheck", "CenterFocusStrong",
    "SelectAll", "Deselect", "Image", "PhotoCamera" -> GlyphMotion.Scan
    "Edit" -> GlyphMotion.Pen
    "Search" -> GlyphMotion.Lens
    "Visibility", "VisibilityOff" -> GlyphMotion.Blink
    "WaterDrop", "Bloodtype", "LocationOn", "PushPin" -> GlyphMotion.Drop
    "Medication", "Vaccines", "MusicNote", "TipsAndUpdates",
    "WbTwilight", "Palette", "DarkMode", "Bedtime", "Routine",
    "AutoAwesome" -> GlyphMotion.Lift
    "Timer", "HourglassEmpty",
    "Watch" -> GlyphMotion.Time
    "Remove", "ChangeHistory", "Functions", "Add", "AddCircle",
    "BookmarkAdd", "PersonAdd", "Close" -> GlyphMotion.Grow
    "Fullscreen", "WidthFull", "WidthNormal", "CropSquare",
    "DeveloperMode", "SettingsEthernet" -> GlyphMotion.Split
    "Layers", "ContentCopy", "Devices", "PictureInPicture",
    "Group", "PeopleAlt", "Hub", "Lan",
    "Link" -> GlyphMotion.Expand
    "DateRange", "Event", "EventBusy", "DeleteForever",
    "DeleteSweep", "Save", "FolderOpen", "Storefront", "Message",
    "Sms", "Label", "Badge", "AccountCircle", "Person",
    "ChildCare", "MedicalServices", "Calculate", "MonitorWeight",
    "HealthAndSafety", "Shield", "Security", "Smartphone", "PhoneAndroid",
    "ScreenLockPortrait", "BatterySaver", "Cloud",
    "CloudQueue", "BugReport", "Science", "Straighten" -> GlyphMotion.Reveal
    "Password", "TouchApp", "RadioButtonUnchecked", "Stop", "Warning",
    "WarningAmber", "Error", "Info", "Help", "NewReleases",
    "FlashOn", "FlashOff", "BluetoothDisabled", "AlarmOff", "NotificationsPaused",
    "VolumeOff", "SignalWifiOff", "LinkOff", "KeyOff", "Block",
    "DoNotDisturbOn" -> GlyphMotion.Signal
    else -> GlyphMotion.Reveal
}
