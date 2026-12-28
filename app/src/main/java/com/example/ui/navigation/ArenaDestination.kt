package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

enum class ArenaDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    HOME("home", "Home", Icons.Outlined.Dashboard, Icons.Rounded.Dashboard),
    CHAT("chat", "Chat", Icons.Outlined.ChatBubbleOutline, Icons.Rounded.ChatBubble),
    RESEARCH("research", "Research", Icons.Outlined.TravelExplore, Icons.Rounded.TravelExplore),
    PROJECTS("projects", "Projects", Icons.Outlined.FolderOpen, Icons.Rounded.Folder),
    MEMORY("memory", "Memory", Icons.Outlined.Psychology, Icons.Rounded.Psychology),
    LIBRARY("library", "Library", Icons.Outlined.Description, Icons.Rounded.Description),
    AGENTS("agents", "Agents", Icons.Outlined.SmartToy, Icons.Rounded.SmartToy),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings)
}
