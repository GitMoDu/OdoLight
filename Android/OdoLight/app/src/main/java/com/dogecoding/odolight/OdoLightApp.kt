package com.dogecoding.odolight

import android.app.Application
import com.dogecoding.odolight.data.LampIconStorage
import com.dogecoding.odolight.data.OdoLightRepository
import com.dogecoding.odolight.data.db.OdoLightDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OdoLightApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: OdoLightDatabase
        private set

    lateinit var iconStorage: LampIconStorage
        private set

    lateinit var repository: OdoLightRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = OdoLightDatabase.getInstance(this)
        iconStorage = LampIconStorage(this)
        repository = OdoLightRepository(
            context = this,
            dao = database.odoLightDao(),
            iconStorage = iconStorage,
        )

        appScope.launch {
            repository.seedDemoLampsIfFirstRun()
        }
    }
}
