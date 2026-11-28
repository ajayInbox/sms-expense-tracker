package com.tracker.mvp.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

object CategoryIconMapper {
    fun iconFor(iconKey: String): ImageVector = when (iconKey.lowercase()) {
        "restaurant" -> Icons.Rounded.Restaurant
        "shopping_cart" -> Icons.Rounded.ShoppingCart
        "directions_car" -> Icons.Rounded.DirectionsCar
        "receipt_long" -> Icons.Rounded.ReceiptLong
        "shopping_bag" -> Icons.Rounded.ShoppingBag
        "medical_services" -> Icons.Rounded.MedicalServices
        "subscriptions" -> Icons.Rounded.Subscriptions
        "swap_horiz" -> Icons.Rounded.SwapHoriz
        "coffee" -> Icons.Rounded.LocalCafe
        else -> Icons.Rounded.Category
    }

    fun colorFor(hex: String): Color {
        return try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (_: Exception) {
            Color(0xFF64748B)
        }
    }
}
