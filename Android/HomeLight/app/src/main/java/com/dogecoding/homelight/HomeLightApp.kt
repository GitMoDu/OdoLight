package com.dogecoding.homelight

import android.app.Application
import com.dogecoding.homelight.data.HomeLightRepository
import com.dogecoding.homelight.data.LampIconStorage
import com.dogecoding.homelight.data.db.HomeLightDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HomeLightApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: HomeLightDatabase
        private set

    lateinit var iconStorage: LampIconStorage
        private set

    lateinit var repository: HomeLightRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = HomeLightDatabase.getInstance(this)
        iconStorage = LampIconStorage(this)
        repository = HomeLightRepository(
            context = this,
            dao = database.homeLightDao(),
            iconStorage = iconStorage,
        )

        appScope.launch {
            repository.seedDemoLampsIfFirstRun()
        }
    }
}
