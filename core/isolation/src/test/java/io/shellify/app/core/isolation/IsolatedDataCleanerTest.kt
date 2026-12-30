package io.shellify.app.core.isolation

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.ResolveIsolationIdUseCase
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class IsolatedDataCleanerTest {

    private val isolationManager = mockk<IsolationManager>(relaxed = true)

    private val withoutCertificates = mutableListOf<Long>()
    private val announced = mutableListOf<String>()

    private val shared = Category(id = 1L, name = "Google", sharedSpace = true)
    private val notShared = Category(id = 2L, name = "News", sharedSpace = false)

    private val gmail = app(1L, "iso-gmail", shared.id)
    private val drive = app(2L, "iso-drive", shared.id)
    private val reader = app(3L, "iso-reader", notShared.id)
    private val loner = app(4L, "iso-loner", null)

    @Test
    fun `clearApp clears the private and the shared partition`() = runTest {
        cleaner(gmail, drive).clearApp(gmail)
        verifyCleared("iso-gmail", "cat_1")
    }

    @Test
    fun `clearApp only clears the private partition when the category does not share`() = runTest {
        cleaner(reader).clearApp(reader)
        verifyCleared("iso-reader")
    }

    @Test
    fun `clearApp only clears the private partition without a category`() = runTest {
        cleaner(loner).clearApp(loner)
        verifyCleared("iso-loner")
    }

    @Test
    fun `clearApp of an incognito app leaves its category's shared space alone`() = runTest {
        val incognito = gmail.copy(alwaysIncognito = true)
        cleaner(incognito, drive).clearApp(incognito)
        verifyCleared("iso-gmail")
    }

    @Test
    fun `clearApp of a Tor app leaves its category's shared space alone`() = runTest {
        val tor = gmail.copy(useTor = true)
        cleaner(tor, drive).clearApp(tor)
        verifyCleared("iso-gmail")
    }

    @Test
    fun `clearDeletedApp keeps the shared space while a sibling uses it`() = runTest {
        cleaner(gmail, drive).clearDeletedApp(gmail)
        verifyCleared("iso-gmail")
    }

    @Test
    fun `clearDeletedApp clears the shared space with its last app`() = runTest {
        cleaner(gmail, reader, loner).clearDeletedApp(gmail)
        verifyCleared("iso-gmail", "cat_1")
    }

    @Test
    fun `clearDeletedApp does not count incognito siblings as users of the shared space`() = runTest {
        cleaner(gmail, drive.copy(alwaysIncognito = true)).clearDeletedApp(gmail)
        verifyCleared("iso-gmail", "cat_1")
    }

    @Test
    fun `clearSharedSpace clears the space even when sharing is off`() = runTest {
        cleaner().clearSharedSpace(notShared)
        verifyCleared("cat_2")
    }

    @Test
    fun `clearAll clears every app and every category whatever its flag`() = runTest {
        cleaner(gmail, reader, loner).clearAll()
        verifyCleared("iso-gmail", "iso-reader", "iso-loner", "cat_1", "cat_2")
    }

    @Test
    fun `client certificates are forgotten for the app itself and not for its siblings`() = runTest {
        cleaner(gmail, drive).clearApp(gmail)
        cleaner(gmail, drive).clearDeletedApp(drive)
        assertEquals(listOf(gmail.id, drive.id), withoutCertificates)
    }

    @Test
    fun `clearAll forgets the client certificates of every app`() = runTest {
        cleaner(gmail, reader, loner).clearAll()
        assertEquals(listOf(gmail.id, reader.id, loner.id), withoutCertificates)
    }

    @Test
    fun `clearing a shared space keeps the client certificates of its apps`() = runTest {
        cleaner(gmail).clearSharedSpace(shared)
        assertEquals(emptyList<Long>(), withoutCertificates)
    }

    private fun app(id: Long, isolationId: String, categoryId: Long?) =
        WebApp(id = id, name = "App$id", url = "https://app$id.test", isolationId = isolationId, categoryId = categoryId)

    private fun cleaner(vararg apps: WebApp): IsolatedDataCleaner {
        val getWebApps = mockk<GetWebAppsUseCase>()
        val getCategories = mockk<GetCategoriesUseCase>()
        every { getWebApps() } returns flowOf(apps.toList())
        every { getCategories() } returns flowOf(listOf(shared, notShared))
        return IsolatedDataCleaner(
            isolationManager,
            getWebApps,
            getCategories,
            ResolveIsolationIdUseCase(),
            onClearing = { announced += it },
            clearClientCertificates = { withoutCertificates += it },
        )
    }

    private fun verifyCleared(vararg ids: String) {
        ids.forEach { id -> coVerify(exactly = 1) { isolationManager.clearData(id) } }
        coVerify(exactly = ids.size) { isolationManager.clearData(any()) }
        assertEquals("pages that use the data are told", ids.toSet(), announced.toSet())
    }
}
