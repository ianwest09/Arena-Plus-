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
    TASK_RUNNER("task_runner", "Task Runner", Icons.Outlined.AutoMode, Icons.Rounded.AutoMode),
    ROUTING("routing", "Routing", Icons.Outlined.AltRoute, Icons.Rounded.AltRoute),
    ARENA_WEB("arena_web", "Arena.ai Free", Icons.Outlined.Public, Icons.Rounded.Public),
    USAGE("usage", "Usage & Cost", Icons.Outlined.Analytics, Icons.Rounded.Analytics),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings)
}
