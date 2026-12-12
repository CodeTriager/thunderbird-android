package com.fsck.k9.ui.attachmentedit

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Dispatchers for file and bitmap work; tests replace them to keep native graphics on the test thread. */
internal object EditDispatchers {
    var io: CoroutineDispatcher = Dispatchers.IO
    var render: CoroutineDispatcher = Dispatchers.Default
}
