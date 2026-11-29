package com.minimart.pos.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minimart.pos.data.repository.ApprovalRepository
import com.minimart.pos.data.repository.ApprovalResult
import com.minimart.pos.util.AuditEvent
import com.minimart.pos.util.AuditLogger
import com.minimart.pos.util.ErrorAdvice
import com.minimart.pos.util.Lang
import com.minimart.pos.util.SensitiveAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Asks an owner or manager to approve something a cashier cannot do alone. Every try, good or bad, goes in the activity log. */
@HiltViewModel
class ApprovalViewModel @Inject constructor(
    private val repo: ApprovalRepository,
    private val audit: AuditLogger
) : ViewModel() {
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun clearError() { _error.value = null }

    fun approve(pin: String, action: SensitiveAction, detail: String, onApproved: (supervisor: String) -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                when (val r = repo.approve(pin.trim())) {
                    is ApprovalResult.Approved -> {
                        _error.value = null
                        audit.log(AuditEvent.APPROVAL_GRANTED, detail = "${action.name} approved by ${r.supervisor.displayName}. $detail")
                        onApproved(r.supervisor.displayName)
                    }
                    ApprovalResult.Wrong -> {
                        audit.log(AuditEvent.APPROVAL_DENIED, detail = "${action.name} wrong supervisor PIN. $detail")
                        _error.value = Lang.t("That PIN did not work. Ask an owner or manager.", "الرمز غير صحيح. اطلب من المالك أو المدير.")
                    }
                    is ApprovalResult.Locked -> {
                        audit.log(AuditEvent.APPROVAL_DENIED, detail = "${action.name} approval locked after wrong PINs. $detail")
                        _error.value = Lang.t("Too many wrong PINs. Try again in ${r.seconds} seconds.", "محاولات خاطئة كثيرة. حاول بعد ${r.seconds} ثانية.")
                    }
                }
            } catch (e: Exception) {
                _error.value = ErrorAdvice.explain(e, Lang.t("checking the PIN", "التحقق من الرمز"))
            } finally { _busy.value = false }
        }
    }
}
