package tk.glucodata.ui.components

// Filled and outline variants share their geometry and motion.
internal enum class GlyphMotion {
    Custom, Details, Actions, Marks, Connections,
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
    Reveal
}

internal fun motionFor(glyph: String): GlyphMotion = when (glyph) {
    "Restaurant", "Pause", "SpaceDashboard", "Tune",
    "ShowChart", "Share", "LightMode", "Key",
    "Lock", "History" -> GlyphMotion.Custom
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
    "TrackChanges", "DonutLarge", "Api", "SettingsBackupRestore",
    "Sync", "Restore", "Update", "Repeat",
    "Public", "Language", "BluetoothConnected", "BluetoothSearching",
    "BluetoothAudio", "Wifi", "Nfc" -> GlyphMotion.Connections
    "DataSaverOff", "Settings", "Refresh", "Autorenew",
    "RestartAlt", "Webhook" -> GlyphMotion.Spin
    "SettingsAccessibility", "Alarm", "Bluetooth", "VolumeUp",
    "EditNote", "MusicNote", "DarkMode", "Bedtime",
    "AutoAwesome", "Timer", "Watch", "BookmarkAdd",
    "PersonAdd", "Fullscreen", "ContentCopy", "Devices",
    "PictureInPicture", "Group", "PeopleAlt", "AccountCircle",
    "Person", "ChildCare", "Cloud", "CloudQueue",
    "BugReport" -> GlyphMotion.Actions
    "Notifications", "NotificationsActive", "AddAlert", "Doorbell",
    "Snooze" -> GlyphMotion.Ring
    "Vibration" -> GlyphMotion.Vibrate
    "Sensors", "Radio", "RecordVoiceOver", "Headphones" -> GlyphMotion.Wave
    "Check", "CheckCircle", "LocationOn", "SettingsEthernet",
    "Save", "Label", "Badge", "MedicalServices",
    "HealthAndSafety", "Shield", "Security", "Smartphone",
    "PhoneAndroid", "ScreenLockPortrait", "TouchApp", "RadioButtonUnchecked",
    "Stop", "Warning", "WarningAmber", "Error",
    "Info", "Help", "NewReleases", "FlashOn",
    "FlashOff", "BluetoothDisabled", "AlarmOff", "NotificationsPaused",
    "VolumeOff", "SignalWifiOff", "LinkOff", "KeyOff",
    "Block", "DoNotDisturbOn" -> GlyphMotion.Marks
    "DoneAll", "VerifiedUser", "Timeline", "Insights",
    "Analytics", "AreaChart", "PlaylistAdd", "FactCheck",
    "LegendToggle", "AltRoute" -> GlyphMotion.Draw
    "QrCode", "QrCodeScanner", "Fingerprint", "NetworkCheck",
    "CenterFocusStrong", "SelectAll", "Deselect", "Image" -> GlyphMotion.Scan
    "PhotoCamera", "DateRange", "Event", "EventBusy",
    "DeleteForever", "DeleteSweep", "FolderOpen", "Storefront",
    "Message", "Sms", "Calculate", "MonitorWeight",
    "BatterySaver", "Science", "Straighten", "Password" -> GlyphMotion.Details
    "Edit" -> GlyphMotion.Pen
    "Search" -> GlyphMotion.Lens
    "Visibility", "VisibilityOff" -> GlyphMotion.Blink
    "WaterDrop", "Bloodtype", "PushPin" -> GlyphMotion.Drop
    "Medication", "Vaccines", "TipsAndUpdates", "WbTwilight",
    "Palette", "Routine" -> GlyphMotion.Lift
    "HourglassEmpty" -> GlyphMotion.Time
    "Remove", "ChangeHistory", "Functions", "Add",
    "FontSize", "AddCircle", "Close" -> GlyphMotion.Grow
    "WidthFull", "WidthNormal", "CropSquare", "DeveloperMode" -> GlyphMotion.Split
    "Layers", "Hub", "Lan", "Link" -> GlyphMotion.Expand
    else -> GlyphMotion.Reveal
}
