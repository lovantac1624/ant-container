package hieu9779.automate.core.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Help
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Centralized app icon definitions.
 * Uses Material Icons as the base, organized by category.
 * This allows easy icon replacement if switching to a different icon set.
 */
object AppIcons {
    
    // region Navigation Icons
    object Navigation {
        val Back: ImageVector = Icons.AutoMirrored.Filled.ArrowBack
        val BackOutlined: ImageVector = Icons.AutoMirrored.Outlined.ArrowBack
        val Forward: ImageVector = Icons.AutoMirrored.Filled.ArrowForward
        val Close: ImageVector = Icons.Filled.Close
        val Menu: ImageVector = Icons.Filled.Menu
        val MoreVert: ImageVector = Icons.Filled.MoreVert
        val MoreHoriz: ImageVector = Icons.Filled.MoreHoriz
        val ExpandMore: ImageVector = Icons.Filled.ExpandMore
        val ExpandLess: ImageVector = Icons.Filled.ExpandLess
        val ChevronRight: ImageVector = Icons.Filled.ChevronRight
        val ChevronLeft: ImageVector = Icons.Filled.ChevronLeft
        val Home: ImageVector = Icons.Filled.Home
        val HomeOutlined: ImageVector = Icons.Outlined.Home
    }
    // endregion

    // region Bottom Navigation Icons
    object BottomNav {
        val Macros: ImageVector = Icons.Filled.PlayCircle
        val MacrosOutlined: ImageVector = Icons.Outlined.PlayCircle
        val Gallery: ImageVector = Icons.Filled.Explore
        val GalleryOutlined: ImageVector = Icons.Outlined.Explore
        val Templates: ImageVector = Icons.Filled.GridView
        val TemplatesOutlined: ImageVector = Icons.Outlined.GridView
        val Settings: ImageVector = Icons.Filled.Settings
        val SettingsOutlined: ImageVector = Icons.Outlined.Settings
    }
    // endregion

    // region Action Icons
    object Action {
        val Add: ImageVector = Icons.Filled.Add
        val Edit: ImageVector = Icons.Filled.Edit
        val EditOutlined: ImageVector = Icons.Outlined.Edit
        val Delete: ImageVector = Icons.Filled.Delete
        val DeleteOutlined: ImageVector = Icons.Outlined.Delete
        val Copy: ImageVector = Icons.Filled.ContentCopy
        val Paste: ImageVector = Icons.Filled.ContentPaste
        val Cut: ImageVector = Icons.Filled.ContentCut
        val Share: ImageVector = Icons.Filled.Share
        val ShareOutlined: ImageVector = Icons.Outlined.Share
        val Download: ImageVector = Icons.Filled.Download
        val Upload: ImageVector = Icons.Filled.Upload
        val Refresh: ImageVector = Icons.Filled.Refresh
        val Search: ImageVector = Icons.Filled.Search
        val Filter: ImageVector = Icons.Filled.FilterList
        val Sort: ImageVector = Icons.AutoMirrored.Filled.Sort
        val Save: ImageVector = Icons.Filled.Save
        val Undo: ImageVector = Icons.Filled.Undo
        val Redo: ImageVector = Icons.Filled.Redo
        val Clear: ImageVector = Icons.Filled.Clear
        val Done: ImageVector = Icons.Filled.Done
        val DoneAll: ImageVector = Icons.Filled.DoneAll
        val Cancel: ImageVector = Icons.Filled.Cancel
        val Send: ImageVector = Icons.Filled.Send
        val Print: ImageVector = Icons.Filled.Print
        val Archive: ImageVector = Icons.Filled.Archive
        val Unarchive: ImageVector = Icons.Filled.Unarchive
    }
    // endregion

    // region Macro & Execution Icons
    object Macro {
        val Play: ImageVector = Icons.Filled.PlayArrow
        val PlayOutlined: ImageVector = Icons.Outlined.PlayArrow
        val PlayCircle: ImageVector = Icons.Filled.PlayCircle
        val Pause: ImageVector = Icons.Filled.Pause
        val Stop: ImageVector = Icons.Filled.Stop
        val Record: ImageVector = Icons.Filled.FiberManualRecord
        val Replay: ImageVector = Icons.Filled.Replay
        val Loop: ImageVector = Icons.Filled.Loop
        val Schedule: ImageVector = Icons.Filled.Schedule
        val Timer: ImageVector = Icons.Filled.Timer
        val Speed: ImageVector = Icons.Filled.Speed
        val Bolt: ImageVector = Icons.Filled.Bolt
        val AutoMode: ImageVector = Icons.Filled.AutoMode
        val Automation: ImageVector = Icons.Filled.SmartToy
    }
    // endregion

    // region Gesture & Input Icons
    object Gesture {
        val Touch: ImageVector = Icons.Filled.TouchApp
        val Swipe: ImageVector = Icons.Filled.Swipe
        val PinchZoom: ImageVector = Icons.Filled.ZoomIn
        val Keyboard: ImageVector = Icons.Filled.Keyboard
        val Mouse: ImageVector = Icons.Filled.Mouse
        val Gesture: ImageVector = Icons.Filled.Gesture
    }
    // endregion

    // region Status Icons
    object Status {
        val Success: ImageVector = Icons.Filled.CheckCircle
        val SuccessOutlined: ImageVector = Icons.Outlined.CheckCircle
        val Error: ImageVector = Icons.Filled.Error
        val ErrorOutlined: ImageVector = Icons.Outlined.ErrorOutline
        val Warning: ImageVector = Icons.Filled.Warning
        val WarningOutlined: ImageVector = Icons.Outlined.Warning
        val Info: ImageVector = Icons.Filled.Info
        val InfoOutlined: ImageVector = Icons.Outlined.Info
        val Help: ImageVector = Icons.AutoMirrored.Filled.Help
        val HelpOutlined: ImageVector = Icons.AutoMirrored.Outlined.Help
        val Pending: ImageVector = Icons.Filled.Pending
        val Sync: ImageVector = Icons.Filled.Sync
        val SyncProblem: ImageVector = Icons.Filled.SyncProblem
        val SyncDisabled: ImageVector = Icons.Filled.SyncDisabled
        val CloudDone: ImageVector = Icons.Filled.CloudDone
        val CloudOff: ImageVector = Icons.Filled.CloudOff
        val CloudUpload: ImageVector = Icons.Filled.CloudUpload
        val CloudDownload: ImageVector = Icons.Filled.CloudDownload
    }
    // endregion

    // region Content Icons
    object Content {
        val Folder: ImageVector = Icons.Filled.Folder
        val FolderOutlined: ImageVector = Icons.Outlined.Folder
        val FolderOpen: ImageVector = Icons.Filled.FolderOpen
        val File: ImageVector = Icons.Filled.InsertDriveFile
        val FileOutlined: ImageVector = Icons.Outlined.InsertDriveFile
        val Image: ImageVector = Icons.Filled.Image
        val ImageOutlined: ImageVector = Icons.Outlined.Image
        val Photo: ImageVector = Icons.Filled.Photo
        val PhotoCamera: ImageVector = Icons.Filled.PhotoCamera
        val PhotoCameraOutlined: ImageVector = Icons.Outlined.PhotoCamera
        val Screenshot: ImageVector = Icons.Filled.Screenshot
        val List: ImageVector = Icons.AutoMirrored.Filled.List
        val Grid: ImageVector = Icons.Filled.GridView
        val ViewModule: ImageVector = Icons.Filled.ViewModule
        val ViewList: ImageVector = Icons.Filled.ViewList
        val Category: ImageVector = Icons.Filled.Category
        val Label: ImageVector = Icons.Filled.Label
        val LabelOutlined: ImageVector = Icons.Outlined.Label
        val Tag: ImageVector = Icons.Filled.Tag
        val Bookmark: ImageVector = Icons.Filled.Bookmark
        val BookmarkOutlined: ImageVector = Icons.Outlined.BookmarkBorder
    }
    // endregion

    // region Group & Organization Icons
    object Group {
        val Group: ImageVector = Icons.Filled.Folder
        val GroupAdd: ImageVector = Icons.Filled.CreateNewFolder
        val GroupOutlined: ImageVector = Icons.Outlined.Folder
        val Reorder: ImageVector = Icons.Filled.Reorder
        val DragHandle: ImageVector = Icons.Filled.DragHandle
        val MoveUp: ImageVector = Icons.Filled.ArrowUpward
        val MoveDown: ImageVector = Icons.Filled.ArrowDownward
        val Collapse: ImageVector = Icons.Filled.UnfoldLess
        val Expand: ImageVector = Icons.Filled.UnfoldMore
    }
    // endregion

    // region Gallery & Social Icons
    object Gallery {
        val Explore: ImageVector = Icons.Filled.Explore
        val ExploreOutlined: ImageVector = Icons.Outlined.Explore
        val Star: ImageVector = Icons.Filled.Star
        val StarOutlined: ImageVector = Icons.Outlined.StarBorder
        val StarHalf: ImageVector = Icons.Filled.StarHalf
        val Favorite: ImageVector = Icons.Filled.Favorite
        val FavoriteOutlined: ImageVector = Icons.Outlined.FavoriteBorder
        val ThumbUp: ImageVector = Icons.Filled.ThumbUp
        val ThumbUpOutlined: ImageVector = Icons.Outlined.ThumbUp
        val ThumbDown: ImageVector = Icons.Filled.ThumbDown
        val ThumbDownOutlined: ImageVector = Icons.Outlined.ThumbDown
        val Comment: ImageVector = Icons.Filled.Comment
        val CommentOutlined: ImageVector = Icons.Outlined.Comment
        val Reviews: ImageVector = Icons.Filled.RateReview
        val Verified: ImageVector = Icons.Filled.Verified
        val Trending: ImageVector = Icons.Filled.TrendingUp
        val New: ImageVector = Icons.Filled.NewReleases
        val Popular: ImageVector = Icons.Filled.Whatshot
        val Person: ImageVector = Icons.Filled.Person
        val PersonOutlined: ImageVector = Icons.Outlined.Person
        val People: ImageVector = Icons.Filled.People
        val PeopleOutlined: ImageVector = Icons.Outlined.People
        val Public: ImageVector = Icons.Filled.Public
        val PublicOff: ImageVector = Icons.Filled.PublicOff
    }
    // endregion

    // region Settings Icons
    object Settings {
        val Settings: ImageVector = Icons.Filled.Settings
        val SettingsOutlined: ImageVector = Icons.Outlined.Settings
        val Tune: ImageVector = Icons.Filled.Tune
        val Palette: ImageVector = Icons.Filled.Palette
        val PaletteOutlined: ImageVector = Icons.Outlined.Palette
        val DarkMode: ImageVector = Icons.Filled.DarkMode
        val LightMode: ImageVector = Icons.Filled.LightMode
        val Brightness: ImageVector = Icons.Filled.BrightnessAuto
        val Language: ImageVector = Icons.Filled.Language
        val Notifications: ImageVector = Icons.Filled.Notifications
        val NotificationsOutlined: ImageVector = Icons.Outlined.Notifications
        val NotificationsOff: ImageVector = Icons.Filled.NotificationsOff
        val Security: ImageVector = Icons.Filled.Security
        val Lock: ImageVector = Icons.Filled.Lock
        val LockOpen: ImageVector = Icons.Filled.LockOpen
        val Privacy: ImageVector = Icons.Filled.PrivacyTip
        val Storage: ImageVector = Icons.Filled.Storage
        val Backup: ImageVector = Icons.Filled.Backup
        val Restore: ImageVector = Icons.Filled.RestorePage
        val Update: ImageVector = Icons.Filled.SystemUpdate
        val About: ImageVector = Icons.Filled.Info
        val Feedback: ImageVector = Icons.Filled.Feedback
        val Bug: ImageVector = Icons.Filled.BugReport
        val Code: ImageVector = Icons.Filled.Code
    }
    // endregion

    // region Permission Icons
    object Permission {
        val Accessibility: ImageVector = Icons.Filled.Accessibility
        val AccessibilityNew: ImageVector = Icons.Filled.AccessibilityNew
        val Layers: ImageVector = Icons.Filled.Layers
        val LayersOutlined: ImageVector = Icons.Outlined.Layers
        val PhoneAndroid: ImageVector = Icons.Filled.PhoneAndroid
        val AdminPanel: ImageVector = Icons.Filled.AdminPanelSettings
        val Shield: ImageVector = Icons.Filled.Shield
        val VerifiedUser: ImageVector = Icons.Filled.VerifiedUser
        val Key: ImageVector = Icons.Filled.Key
        val Fingerprint: ImageVector = Icons.Filled.Fingerprint
    }
    // endregion

    // region Category Icons (for macros)
    object Category {
        val Gaming: ImageVector = Icons.Filled.SportsEsports
        val SocialMedia: ImageVector = Icons.Filled.Share
        val Productivity: ImageVector = Icons.Filled.WorkHistory
        val Utility: ImageVector = Icons.Filled.Build
        val Automation: ImageVector = Icons.Filled.SmartToy
        val Accessibility: ImageVector = Icons.Filled.Accessibility
        val Testing: ImageVector = Icons.Filled.Science
        val Custom: ImageVector = Icons.Filled.AutoAwesome
        val System: ImageVector = Icons.Filled.SettingsApplications
        val Navigation: ImageVector = Icons.Filled.Navigation
        val Media: ImageVector = Icons.Filled.VideoLibrary
        val Communication: ImageVector = Icons.Filled.Chat
        val Finance: ImageVector = Icons.Filled.AccountBalance
        val Shopping: ImageVector = Icons.Filled.ShoppingCart
        val Health: ImageVector = Icons.Filled.FitnessCenter
        val Travel: ImageVector = Icons.Filled.Flight
        val Education: ImageVector = Icons.Filled.School
        val Entertainment: ImageVector = Icons.Filled.TheaterComedy
    }
    // endregion

    // region Misc Icons
    object Misc {
        val Visibility: ImageVector = Icons.Filled.Visibility
        val VisibilityOff: ImageVector = Icons.Filled.VisibilityOff
        val Link: ImageVector = Icons.Filled.Link
        val LinkOff: ImageVector = Icons.Filled.LinkOff
        val QrCode: ImageVector = Icons.Filled.QrCode
        val QrCodeScanner: ImageVector = Icons.Filled.QrCodeScanner
        val History: ImageVector = Icons.Filled.History
        val Schedule: ImageVector = Icons.Filled.Schedule
        val Event: ImageVector = Icons.Filled.Event
        val DateRange: ImageVector = Icons.Filled.DateRange
        val AccessTime: ImageVector = Icons.Filled.AccessTime
        val Alarm: ImageVector = Icons.Filled.Alarm
        val AlarmOff: ImageVector = Icons.Filled.AlarmOff
        val Power: ImageVector = Icons.Filled.PowerSettingsNew
        val PowerOff: ImageVector = Icons.Filled.PowerOff
        val Wifi: ImageVector = Icons.Filled.Wifi
        val WifiOff: ImageVector = Icons.Filled.WifiOff
        val Bluetooth: ImageVector = Icons.Filled.Bluetooth
        val BluetoothOff: ImageVector = Icons.Filled.BluetoothDisabled
        val LocationOn: ImageVector = Icons.Filled.LocationOn
        val LocationOff: ImageVector = Icons.Filled.LocationOff
        val VolumeUp: ImageVector = Icons.Filled.VolumeUp
        val VolumeOff: ImageVector = Icons.Filled.VolumeOff
        val Vibration: ImageVector = Icons.Filled.Vibration
        val FlashOn: ImageVector = Icons.Filled.FlashOn
        val FlashOff: ImageVector = Icons.Filled.FlashOff
        val BatteryFull: ImageVector = Icons.Filled.BatteryFull
        val BatteryLow: ImageVector = Icons.Filled.BatteryAlert
        val Memory: ImageVector = Icons.Filled.Memory
        val Smartphone: ImageVector = Icons.Filled.Smartphone
        val Tablet: ImageVector = Icons.Filled.Tablet
        val Watch: ImageVector = Icons.Filled.Watch
        val Tv: ImageVector = Icons.Filled.Tv
        val Cast: ImageVector = Icons.Filled.Cast
        val ScreenShare: ImageVector = Icons.Filled.ScreenShare
        val StopScreenShare: ImageVector = Icons.Filled.StopScreenShare
    }
    // endregion

    // region Premium/Subscription Icons
    object Premium {
        val Crown: ImageVector = Icons.Filled.Stars
        val Diamond: ImageVector = Icons.Filled.Diamond
        val Workspace: ImageVector = Icons.Filled.WorkspacePremium
        val Verified: ImageVector = Icons.Filled.Verified
        val Upgrade: ImageVector = Icons.Filled.Upgrade
        val Loyalty: ImageVector = Icons.Filled.Loyalty
        val CardGift: ImageVector = Icons.Filled.CardGiftcard
        val Payment: ImageVector = Icons.Filled.Payment
        val CreditCard: ImageVector = Icons.Filled.CreditCard
        val Receipt: ImageVector = Icons.Filled.Receipt
    }
    // endregion
}

/**
 * Extension to get icon for a macro category string.
 */
fun getMacroCategoryIcon(category: String): ImageVector {
    return when (category.lowercase()) {
        "gaming", "game", "games" -> AppIcons.Category.Gaming
        "social", "social media", "socialmedia" -> AppIcons.Category.SocialMedia
        "productivity", "work" -> AppIcons.Category.Productivity
        "utility", "utilities", "tool", "tools" -> AppIcons.Category.Utility
        "automation", "auto" -> AppIcons.Category.Automation
        "accessibility", "a11y" -> AppIcons.Category.Accessibility
        "testing", "test", "debug" -> AppIcons.Category.Testing
        "system", "settings" -> AppIcons.Category.System
        "navigation", "nav" -> AppIcons.Category.Navigation
        "media", "video", "music" -> AppIcons.Category.Media
        "communication", "chat", "message" -> AppIcons.Category.Communication
        "finance", "money", "banking" -> AppIcons.Category.Finance
        "shopping", "shop", "store" -> AppIcons.Category.Shopping
        "health", "fitness" -> AppIcons.Category.Health
        "travel", "transport" -> AppIcons.Category.Travel
        "education", "learning" -> AppIcons.Category.Education
        "entertainment", "fun" -> AppIcons.Category.Entertainment
        else -> AppIcons.Category.Custom
    }
}

/**
 * Extension to get icon for action type.
 */
fun getActionTypeIcon(actionType: String): ImageVector {
    return when (actionType.lowercase()) {
        "tap", "click", "touch" -> AppIcons.Gesture.Touch
        "swipe", "scroll" -> AppIcons.Gesture.Swipe
        "pinch", "zoom" -> AppIcons.Gesture.PinchZoom
        "type", "text", "input", "keyboard" -> AppIcons.Gesture.Keyboard
        "wait", "delay", "sleep" -> AppIcons.Macro.Timer
        "loop", "repeat" -> AppIcons.Macro.Loop
        "condition", "if" -> AppIcons.Action.Filter
        "screenshot", "capture" -> AppIcons.Content.Screenshot
        "launch", "open", "app" -> AppIcons.Misc.Smartphone
        else -> AppIcons.Macro.Bolt
    }
}
