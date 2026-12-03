package hieu9779.automate.feature.macro.list.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Predefined Material Icons for group customization
 */
object GroupIcons {
    
    data class IconItem(
        val name: String,
        val icon: ImageVector
    )
    
    val icons = listOf(
        IconItem("Folder", Icons.Default.Folder),
        IconItem("Apps", Icons.Default.Apps),
        IconItem("Games", Icons.Default.Games),
        IconItem("Work", Icons.Default.Work),
        IconItem("Home", Icons.Default.Home),
        IconItem("Star", Icons.Default.Star),
        IconItem("Favorite", Icons.Default.Favorite),
        IconItem("ShoppingCart", Icons.Default.ShoppingCart),
        IconItem("AttachMoney", Icons.Default.AttachMoney),
        IconItem("AccountBalance", Icons.Default.AccountBalance),
        IconItem("Flight", Icons.Default.Flight),
        IconItem("DirectionsCar", Icons.Default.DirectionsCar),
        IconItem("Restaurant", Icons.Default.Restaurant),
        IconItem("LocalCafe", Icons.Default.LocalCafe),
        IconItem("FitnessCenter", Icons.Default.FitnessCenter),
        IconItem("MusicNote", Icons.Default.MusicNote),
        IconItem("Movie", Icons.Default.Movie),
        IconItem("Photo", Icons.Default.Photo),
        IconItem("Message", Icons.AutoMirrored.Filled.Message),
        IconItem("Email", Icons.Default.Email),
        IconItem("Phone", Icons.Default.Phone),
        IconItem("Notifications", Icons.Default.Notifications),
        IconItem("Settings", Icons.Default.Settings),
        IconItem("Build", Icons.Default.Build),
        IconItem("Code", Icons.Default.Code),
        IconItem("BugReport", Icons.Default.BugReport)
    )
    
    fun getIcon(name: String): ImageVector {
        return icons.find { it.name == name }?.icon ?: Icons.Default.Folder
    }
}
