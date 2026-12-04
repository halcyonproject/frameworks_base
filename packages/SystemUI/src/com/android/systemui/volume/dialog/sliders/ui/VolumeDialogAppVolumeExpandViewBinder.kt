package com.android.systemui.volume.dialog.sliders.ui

import android.view.View
import android.widget.ImageButton
import com.android.app.tracing.coroutines.launchInTraced
import com.android.app.tracing.coroutines.launchTraced
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialogScope
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogVisibilityInteractor
import com.android.systemui.volume.dialog.sliders.domain.interactor.VolumeDialogSlidersInteractor
import com.android.systemui.volume.dialog.ui.binder.ViewBinder
import com.android.systemui.volume.dialog.ui.viewmodel.VolumeDialogViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach

/** Binds the inline per-app volume expand/collapse chevron button. */
@VolumeDialogScope
class VolumeDialogAppVolumeExpandViewBinder
@Inject
constructor(
    private val slidersInteractor: VolumeDialogSlidersInteractor,
    private val visibilityInteractor: VolumeDialogVisibilityInteractor,
    private val dialogViewModel: VolumeDialogViewModel,
) : ViewBinder {
    override fun CoroutineScope.bind(view: View) {
        val expandButton =
            view.requireViewById<ImageButton>(R.id.volume_dialog_app_volume_expand)

        launchTraced("VDAVEVB#addTouchableBounds") {
            dialogViewModel.addTouchableBounds(expandButton)
        }

        expandButton.setColorFilter(
            expandButton.context.getColor(com.android.internal.R.color.materialColorPrimary)
        )

        combine(slidersInteractor.isAppVolumesExpandedState, slidersInteractor.sliders) {
                expanded,
                _ ->
                expanded
            }
            .onEach { expanded ->
                val visible = expanded || slidersInteractor.hasActiveAppVolumes()
                expandButton.visibility = if (visible) View.VISIBLE else View.GONE
                expandButton.animate().rotation(if (expanded) 180f else 0f).setDuration(250L).start()
            }
            .launchInTraced("VDAVEVB#state", this)

        expandButton.setOnClickListener {
            slidersInteractor.toggleAppVolumes()
            visibilityInteractor.resetDismissTimeout()
        }
    }
}
