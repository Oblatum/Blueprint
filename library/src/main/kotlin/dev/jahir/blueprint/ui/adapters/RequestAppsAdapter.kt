package dev.jahir.blueprint.ui.adapters

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import dev.jahir.blueprint.R
import dev.jahir.blueprint.data.models.RequestApp
import dev.jahir.blueprint.extensions.shortActivityName
import dev.jahir.blueprint.ui.viewholders.RequestViewHolder
import dev.jahir.frames.extensions.views.inflate

class RequestAppsAdapter(private val onCheckChange: ((requestApp: RequestApp, checked: Boolean) -> Unit)? = null) :
    RecyclerView.Adapter<RequestViewHolder>() {

    private var duplicateLabels: Set<Pair<String, String>> = emptySet()

    var appsToRequest: List<RequestApp> = listOf()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            field = value
            duplicateLabels = value.groupingBy { it.packageName to it.name }
                .eachCount()
                .filterValues { it > 1 }
                .keys
            notifyDataSetChanged()
        }

    var selectedApps: ArrayList<RequestApp> = ArrayList()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            // if (value.isEmpty() && field.isEmpty()) return
            // if (value.isNotEmpty() && value.size < appsToRequest.size) return
            field.clear()
            field.addAll(value)
            notifyDataSetChanged()
        }

    internal fun untoggle(app: RequestApp) {
        val index = try {
            appsToRequest.indexOf(app)
        } catch (e: Exception) {
            -1
        }
        if (index < 0) return
        notifyItemChanged(index)
    }

    internal fun changeAppState(app: RequestApp, selected: Boolean) {
        val index = try {
            appsToRequest.indexOf(app)
        } catch (e: Exception) {
            -1
        }
        if (index < 0) return
        if (selected && selectedApps.size >= appsToRequest.size) return
        if (selected) selectedApps.add(app) else selectedApps.remove(app)
        notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RequestViewHolder =
        RequestViewHolder(parent.inflate(R.layout.item_request))

    override fun onBindViewHolder(holder: RequestViewHolder, position: Int) {
        val app = appsToRequest[position]
        val subtitle = when {
            app.isShortcut -> {
                val tag = holder.itemView.context.getString(R.string.shortcut_entry_tag)
                val detail = if (app.hasExplicitComponent) {
                    shortActivityName(app.packageName, app.component)
                } else {
                    app.shortcutId?.takeIf { it.isNotBlank() } ?: app.packageName
                }
                "$tag · $detail"
            }

            (app.packageName to app.name) in duplicateLabels ->
                shortActivityName(app.packageName, app.component)

            else -> null
        }
        holder.bind(app, selectedApps.any { it == app }, onCheckChange, subtitle)
    }

    override fun onViewRecycled(holder: RequestViewHolder) {
        super.onViewRecycled(holder)
        holder.bind(null, false)
    }

    override fun getItemCount(): Int = appsToRequest.size
}
