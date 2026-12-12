package ai.kubedroid.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase C2: SAF tree URI -> host path decoding for the single opt-in
 * workspace bind. A wrong decode would silently break the mount, so
 * every shape the picker can produce is pinned here.
 */
class WorkspaceFolderUriTest {

    @Test
    fun `primary volume decodes to the internal storage path`() {
        assertEquals(
            "/storage/emulated/0/Documents/notes",
            hostPathFromTreeUri("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2Fnotes"),
        )
    }

    @Test
    fun `primary root tree decodes to the storage root`() {
        assertEquals(
            "/storage/emulated/0",
            hostPathFromTreeUri("content://com.android.externalstorage.documents/tree/primary%3A"),
        )
    }

    @Test
    fun `sd card volume keeps its hardware id`() {
        assertEquals(
            "/storage/ABCD-1234/Projects",
            hostPathFromTreeUri("content://com.android.externalstorage.documents/tree/ABCD-1234%3AProjects"),
        )
    }

    @Test
    fun `plain folder name needs no percent decoding`() {
        assertEquals(
            "/storage/emulated/0/Download",
            hostPathFromTreeUri("content://com.android.externalstorage.documents/tree/primary:Download"),
        )
    }

    @Test
    fun `non tree uris are rejected instead of guessed`() {
        assertNull(hostPathFromTreeUri("content://media/external/file/42"))
        assertNull(hostPathFromTreeUri("file:///storage/emulated/0"))
        assertNull(hostPathFromTreeUri(""))
        assertNull(hostPathFromTreeUri("content://com.example/tree/"))
    }
}
