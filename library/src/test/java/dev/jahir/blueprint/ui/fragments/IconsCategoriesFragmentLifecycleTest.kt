package dev.jahir.blueprint.ui.fragments

import dev.jahir.blueprint.data.models.Icon
import dev.jahir.blueprint.data.models.IconsCategory
import org.junit.Test

/**
 * Regression test ensuring Blueprint Classic does not crash on launch when BlueprintActivity
 * pushes loaded icons or notifies icon shape changes to IconsCategoriesFragment before it has
 * been attached to a host Activity/Context (while HomeFragment is the active tab).
 */
class IconsCategoriesFragmentLifecycleTest {

    @Test
    fun updateAndShapeChangeWhileDetachedDoNotThrow() {
        val fragment = IconsCategoriesFragment()
        val categories = listOf(
            IconsCategory(
                title = "All",
                icons = arrayListOf(Icon("WeChat", 1)),
            ),
        )

        fragment.updateItemsInAdapter(categories)
        fragment.notifyShapeChange()
    }
}
