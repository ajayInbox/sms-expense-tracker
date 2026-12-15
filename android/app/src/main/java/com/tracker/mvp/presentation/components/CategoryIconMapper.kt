package com.tracker.mvp.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

data class CategoryIconOption(
    val key: String,
    val label: String,
    val icon: ImageVector
)

object CategoryIconMapper {
    val selectableIcons: List<CategoryIconOption> = listOf(
        CategoryIconOption("coffee", "Coffee & Tea", Icons.Rounded.LocalCafe),
        CategoryIconOption("restaurant", "Dining", Icons.Rounded.Restaurant),
        CategoryIconOption("shopping_cart", "Groceries", Icons.Rounded.ShoppingCart),
        CategoryIconOption("shopping_bag", "Shopping", Icons.Rounded.ShoppingBag),
        CategoryIconOption("directions_car", "Transport", Icons.Rounded.DirectionsCar),
        CategoryIconOption("local_gas_station", "Fuel", Icons.Rounded.LocalGasStation),
        CategoryIconOption("flight", "Travel", Icons.Rounded.Flight),
        CategoryIconOption("home", "Home & Rent", Icons.Rounded.Home),
        CategoryIconOption("bolt", "Utilities", Icons.Rounded.Bolt),
        CategoryIconOption("receipt_long", "Bills", Icons.Rounded.ReceiptLong),
        CategoryIconOption("phone_android", "Mobile & Wi-Fi", Icons.Rounded.PhoneAndroid),
        CategoryIconOption("medical_services", "Health", Icons.Rounded.MedicalServices),
        CategoryIconOption("fitness_center", "Fitness", Icons.Rounded.FitnessCenter),
        CategoryIconOption("subscriptions", "Subscriptions", Icons.Rounded.Subscriptions),
        CategoryIconOption("movie", "Entertainment", Icons.Rounded.Movie),
        CategoryIconOption("school", "Education", Icons.Rounded.School),
        CategoryIconOption("pets", "Pets", Icons.Rounded.Pets),
        CategoryIconOption("card_giftcard", "Gifts", Icons.Rounded.CardGiftcard),
        CategoryIconOption("savings", "Savings", Icons.Rounded.Savings),
        CategoryIconOption("swap_horiz", "Transfers", Icons.Rounded.SwapHoriz),
        CategoryIconOption("category", "General", Icons.Rounded.Category)
    )

    private val iconsByKey: Map<String, ImageVector> = selectableIcons.associate { it.key to it.icon }

    fun iconFor(iconKey: String): ImageVector =
        iconsByKey[iconKey.lowercase()] ?: Icons.Rounded.Category

    fun colorFor(hex: String): Color {
        return try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (_: Exception) {
            Color(0xFF64748B)
        }
    }
}
