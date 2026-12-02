package com.example.parking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.parking.databinding.ActivityMainBinding
import com.yandex.mapkit.Animation
import com.yandex.mapkit.MapKitFactory
import com.yandex.mapkit.geometry.LinearRing
import com.yandex.mapkit.geometry.Point
import com.yandex.mapkit.map.CameraPosition
import com.yandex.mapkit.map.MapObjectTapListener
import com.yandex.mapkit.map.PolygonMapObject
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "ParkingApp"
        private const val REQUEST_CODE_ADD_CAR = 1001
        private const val PARKING_ID = "0001"
        private const val NOTIF_CHANNEL_ID = "parking_notifications"
        private const val NOTIF_CHANNEL_NAME = "Parking Alerts"
        private const val REQUEST_CODE_POST_NOTIFICATIONS = 2001

        // Ключи для SharedPreferences
        private const val PREFS_NAME = "parking_prefs"
        private const val KEY_IS_PARKED = "is_user_parked"
        private const val KEY_START_TIME = "parking_start_time"
        private const val KEY_PRICE = "parking_price"
    }

    private lateinit var vb: ActivityMainBinding
    private lateinit var mapView: com.yandex.mapkit.mapview.MapView

    // Цвета полигона
    private val blue = Color.argb(128, 0, 0, 255)
    private val green = Color.argb(128, 0, 255, 0)

    // Ссылка на единственный полигон
    private var parkingPolygon: PolygonMapObject? = null

    // «Ручной» выбранный полигон
    private var selectedPolygon: PolygonMapObject? = null
    private var isParkingSelected = false
    private var pollingJob: Job? = null

    // Глобальный polling для статуса нашей машины
    private var globalPollingJob: Job? = null

    // Информация о нашей активной парковке
    private var userPlate: String? = null
    private var isUserParked = false
    private var parkingStartTime: Long = 0L
    private var parkingPrice: Int = 0

    // UI‐таймер (Job из корутины)
    private var timerJob: Job? = null

    // SharedPreferences для сохранения/восстановления состояния парковки
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1) Инициализируем Yandex MapKit
        MapKitFactory.setLocale("ru_RU")
        MapKitFactory.setApiKey(BuildConfig.MAPKIT_API_KEY)
        MapKitFactory.initialize(this)

        // 2) ViewBinding
        vb = ActivityMainBinding.inflate(layoutInflater)
        setContentView(vb.root)

        // 3) Настраиваем SharedPreferences
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 4) Создаём канал уведомлений и (на Android 13+) запрашиваем разрешение
        createNotificationChannel()
        requestNotificationPermissionIfNeeded()

        // 5) Обработка системной кнопки «Назад»
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Если в данный момент активная парковка, просто сворачиваем
                if (isUserParked) {
                    moveTaskToBack(true)
                } else if (isParkingSelected) {
                    deselectParking()
                } else {
                    finish()
                }
            }
        })

        // 6) Настраиваем бургер‐меню
        setupBurgerMenu()

        // 7) Кнопки Zoom in/out
        vb.btnZoomIn.setOnClickListener { changeZoom(+1f) }
        vb.btnZoomOut.setOnClickListener { changeZoom(-1f) }

        // 8) Обработка «Добавить машину»
        vb.tvCarPlaceholder.setOnClickListener {
            startActivityForResult(
                Intent(this, CarInputActivity::class.java),
                REQUEST_CODE_ADD_CAR
            )
        }

        // 9) Подсказка «Укажите номер парковки…»
        vb.tvParkingPlaceholder.setOnClickListener {
            Toast.makeText(
                this,
                "Чтобы выбрать парковку, тапните по прямоугольнику на карте",
                Toast.LENGTH_SHORT
            ).show()
        }

        // 10) Настраиваем карту и полигон
        mapView = vb.mapview
        setupMapAndPolygon()

        // 11) Загружаем баланс и машину пользователя (внутри этого запускаем глобальный polling)
        displayBalanceAndCar()

        // 12) Скрываем контейнеры с деталями парковки изначально
        vb.parkingDetailsContainer.visibility = View.GONE
        vb.activeParkingContainer.visibility = View.GONE
        isUserParked = false

        // 13) Обработчик клика по «+» рядом с балансом – переходим на TopUpActivity
        vb.btnTopUp.setOnClickListener {
            startActivity(Intent(this, TopUpActivity::class.java))
        }

        // 14) Если в SharedPreferences сохранилась активная парковка – восстанавливаем её
        restoreActiveParkingIfNeeded()

        Log.d(TAG, "onCreate: MainActivity запущена")
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Создаём NotificationChannel (Android 8+) */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                NOTIF_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Уведомления о старте и окончании парковки"
                enableLights(true)
                lightColor = Color.GREEN
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
            Log.d(TAG, "NotificationChannel создан")
        }
    }

    /** На Android 13+ запрашиваем разрешение POST_NOTIFICATIONS */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_CODE_POST_NOTIFICATIONS
                )
            } else {
                Log.d(TAG, "Разрешение POST_NOTIFICATIONS уже получено")
            }
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Настройка «бургер‐меню» */
    private fun setupBurgerMenu() {
        val sp = getSharedPreferences("user", MODE_PRIVATE)
        val phone = sp.getString("phone", "+7 ??? ??? ?? ??")!!

        val menuItems = listOf(
            phone,                         // 0 → ProfileActivity
            "Изменить завершённую парковку", // 1 → FinishedTodayActivity
            "Пополнить счёт",              // 2 → TopUpActivity
            "История парковок"             // 3 → HistoryActivity
        )
        vb.menuRecycler.layoutManager = LinearLayoutManager(this)
        vb.menuRecycler.adapter = MenuAdapter(menuItems) { pos ->
            when (pos) {
                0 -> startActivity(Intent(this, ProfileActivity::class.java))
                1 -> startActivity(Intent(this, FinishedTodayActivity::class.java))
                2 -> startActivity(Intent(this, TopUpActivity::class.java))
                3 -> startActivity(Intent(this, HistoryActivity::class.java))
            }
            toggleMenu(false)
        }

        vb.btnMenu.setOnClickListener { toggleMenu(true) }
        vb.btnCloseMenu.setOnClickListener { toggleMenu(false) }
    }

    private fun toggleMenu(show: Boolean) {
        vb.menuOverlay.visibility = if (show) View.VISIBLE else View.GONE
        vb.btnMenu.visibility = if (show) View.GONE else View.VISIBLE
        vb.cardBalance.visibility = if (show) View.GONE else View.VISIBLE
        vb.bottomOverlay.visibility = if (show) View.GONE else View.VISIBLE
        vb.rightButtons.visibility = if (show) View.GONE else View.VISIBLE
        vb.btnSearch.visibility = if (show) View.GONE else View.VISIBLE
    }

    // ────────────────────────────────────────────────────────────────────────────
    private fun changeZoom(dz: Float) {
        val map = mapView.mapWindow.map
        val cam = map.cameraPosition
        map.move(
            CameraPosition(cam.target, cam.zoom + dz, cam.azimuth, cam.tilt),
            Animation(Animation.Type.SMOOTH, 0.25f),
            null
        )
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Рисуем полигон и сохраняем ссылку в parkingPolygon */
    private fun setupMapAndPolygon() {
        val map = mapView.mapWindow.map

        // Центр квадрата (примерные координаты)
        val centerLat = (55.750000 + 55.750100 + 55.749950 + 55.750050) / 4.0
        val centerLon = (37.610000 + 37.610200 + 37.610050 + 37.610250) / 4.0
        val initialPos = CameraPosition(Point(centerLat, centerLon), 18f, 0f, 0f)
        map.move(initialPos, Animation(Animation.Type.SMOOTH, 0f), null)

        // Вершины квадрата
        val ring = LinearRing(
            listOf(
                Point(55.750000, 37.610000),
                Point(55.749950, 37.610050),
                Point(55.750050, 37.610250),
                Point(55.750100, 37.610200)
            )
        )

        // Добавляем Polygon и сохраняем
        parkingPolygon = map.mapObjects.addPolygon(
            com.yandex.mapkit.geometry.Polygon(ring, emptyList())
        ).apply {
            fillColor = blue
            strokeColor = Color.BLACK
            strokeWidth = 2f
        }

        // Слушаем тап по полигону – «ручное» выделение
        parkingPolygon?.addTapListener(MapObjectTapListener { obj, _ ->
            // Снимаем выделение с прошлого
            selectedPolygon?.fillColor = blue
            selectedPolygon = obj as PolygonMapObject
            selectedPolygon?.fillColor = green

            // Показываем номер парковки и контейнер с деталями (capacity/free)
            vb.tvParkingPlaceholder.visibility = View.GONE
            vb.tvParkingNumber.visibility = View.VISIBLE
            vb.tvParkingNumber.text = PARKING_ID
            vb.parkingDetailsContainer.visibility = View.VISIBLE

            isParkingSelected = true
            Log.d(TAG, "Парковка выбрана вручную – запускаем локальный polling")
            if (pollingJob == null || pollingJob?.isActive == false) {
                startParkingPolling()
            }
            true
        })
    }

    // ────────────────────────────────────────────────────────────────────────────
    private fun deselectParking() {
        // Снимаем «ручное» выделение
        selectedPolygon?.fillColor = blue
        selectedPolygon = null

        // Скрываем детали
        vb.parkingDetailsContainer.visibility = View.GONE
        vb.tvParkingPlaceholder.visibility = View.VISIBLE
        vb.tvParkingNumber.visibility = View.GONE

        isParkingSelected = false
        pollingJob?.cancel()
        pollingJob = null

        Log.d(TAG, "Парковка снята, локальный polling остановлен")
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Локальный polling для обновления UI (capacity/free) */
    private fun startParkingPolling() {
        pollingJob = CoroutineScope(Dispatchers.IO).launch {
            while (isActive && isParkingSelected) {
                fetchParkingDetailsForUI(PARKING_ID)
                delay(5000)
            }
        }
    }

    /** GET /parkings/{id} и обновление UI для ручной выборки деталей */
    private fun fetchParkingDetailsForUI(parkingId: String) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder()
                .url("http://10.0.2.2:8000/parkings/$parkingId")
                .get()
                .build()
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                response.close()
                return
            }
            val body = response.body?.string().orEmpty()
            response.close()
            if (body.isBlank()) return

            val jo = JSONObject(body)
            val capacity = jo.getInt("capacity")
            val price = jo.getInt("price")
            val platesArray = jo.getJSONArray("plates")
            val occupied = platesArray.length()
            val freeSpaces = capacity - occupied

            runOnUiThread {
                vb.tvParkingCapacity.text = "Мест всего: $capacity"
                vb.tvParkingPrice.text = "Цена: $price ₽/ч"
                vb.tvParkingFree.text = "Свободно: $freeSpaces"
                // Пустой View-отступ уже в разметке добавлен, поэтому лишних действий не требуется
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchParkingDetailsForUI: ошибка: ${e.message}")
            e.printStackTrace()
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Глобальный polling (каждые 5 сек) для уведомлений о заезде/выезде нашей машины */
    private fun startGlobalPolling() {
        if (globalPollingJob == null || globalPollingJob?.isActive == false) {
            globalPollingJob = CoroutineScope(Dispatchers.IO).launch {
                while (isActive) {
                    fetchUserParkingStatus()
                    delay(5000)
                }
            }
            Log.d(TAG, "Глобальный polling запущен")
        }
    }

    /** GET /parkings/{id} и проверка, заехала ли наша машина (plates.contains(userPlate)) */
    private fun fetchUserParkingStatus() {
        val plate = userPlate ?: return

        try {
            val client = OkHttpClient()
            val request = Request.Builder()
                .url("http://10.0.2.2:8000/parkings/$PARKING_ID")
                .get()
                .build()
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                Log.w(TAG, "fetchUserParkingStatus: HTTP ${response.code} ≠ 200")
                response.close()
                return
            }
            val body = response.body?.string().orEmpty()
            response.close()
            if (body.isBlank()) {
                Log.w(TAG, "fetchUserParkingStatus: тело ответа пустое")
                return
            }

            val jo = JSONObject(body)
            val price = jo.getInt("price")
            val platesArray = jo.getJSONArray("plates")
            val platesList = mutableListOf<String>()
            for (i in 0 until platesArray.length()) {
                platesList.add(platesArray.getString(i))
            }
            val currentlyParked = platesList.contains(plate)

            if (currentlyParked && !isUserParked) {
                Log.d(TAG, "fetchUserParkingStatus: обнаружен заезд ($plate)")
                onUserArrived(price)
            } else if (!currentlyParked && isUserParked) {
                Log.d(TAG, "fetchUserParkingStatus: обнаружен выезд ($plate)")
                onUserDeparted()
            } else {
                // Статус не изменился
            }

        } catch (e: Exception) {
            Log.e(TAG, "fetchUserParkingStatus: ошибка: ${e.message}")
            e.printStackTrace()
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Вызывается при первом появлении нашей машины в plates[] (заезд) */
    private fun onUserArrived(price: Int) {
        isUserParked = true
        parkingStartTime = System.currentTimeMillis()
        parkingPrice = price

        // Сохраняем состояние в SharedPreferences
        prefs.edit()
            .putBoolean(KEY_IS_PARKED, true)
            .putLong(KEY_START_TIME, parkingStartTime)
            .putInt(KEY_PRICE, parkingPrice)
            .apply()

        // 1) Отправляем уведомление «Вы припарковались»
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        val startHM = sdf.format(Date(parkingStartTime))
        val title = "Вы припарковались"
        val body = """
            Парковка: $PARKING_ID
            Время начала: $startHM
            Цена: $price ₽/ч
        """.trimIndent()
        Log.d(TAG, "onUserArrived: отправляем уведомление")
        sendMultilineNotification(title, body)

        // 2) Автоматически выделяем полигон нашей парковки (делаем его «зелёным»)
        runOnUiThread {
            // Снимаем предыдущее выделение, если было
            selectedPolygon?.fillColor = blue
            selectedPolygon = parkingPolygon
            parkingPolygon?.fillColor = green
            isParkingSelected = true

            // 3) Обновляем нижний оверлей: скрываем подсказки, показываем номер парковки
            vb.tvParkingPlaceholder.visibility = View.GONE
            vb.tvParkingNumber.visibility = View.VISIBLE
            vb.tvParkingNumber.text = PARKING_ID

            // 4) Переходим в режим активной парковки: показываем activeParkingContainer
            //    и скрываем ручную секцию parkingDetailsContainer
            vb.parkingDetailsContainer.visibility = View.GONE
            vb.activeParkingContainer.visibility = View.VISIBLE
            vb.tvActivePrice.text = "Цена: $price ₽/ч"

            // 5) Запускаем UI‐таймер
            startTimer()
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Вызывается, когда наша машина исчезла из plates[] (выезд) */
    private fun onUserDeparted() {
        isUserParked = false

        // 1) Считаем длительность парковки и итоговую сумму
        val endTime = System.currentTimeMillis()
        val elapsedMs = endTime - parkingStartTime

        val secondsTotal = elapsedMs / 1000
        val h = secondsTotal / 3600
        val m = (secondsTotal % 3600) / 60
        val s = secondsTotal % 60
        val durationStr = String.format("%02d:%02d:%02d", h, m, s)

        val totalCharge = ((parkingPrice.toLong() * elapsedMs) / (1000 * 3600)).toInt()

        // 2) Отправляем уведомление «Парковка завершена»
        val title = "Парковка завершена"
        val body = """
            Парковка: $PARKING_ID
            Длительность: $durationStr
            Сумма к оплате: $totalCharge ₽
        """.trimIndent()
        Log.d(TAG, "onUserDeparted: отправляем уведомление")
        sendMultilineNotification(title, body)

        // 3) Обновляем баланс (после выезда)
        refreshBalanceFromServer()

        // 4) Очищаем состояние SharedPreferences
        prefs.edit()
            .putBoolean(KEY_IS_PARKED, false)
            .remove(KEY_START_TIME)
            .remove(KEY_PRICE)
            .apply()

        // 5) Снимаем выделение полигона, убираем таймер и активную секцию
        runOnUiThread {
            // Полигон клирим в синий
            parkingPolygon?.fillColor = blue
            selectedPolygon = null
            isParkingSelected = false

            // Сброс таймера
            stopTimer()
            vb.tvTimer.text = "00:00:00"

            // Скрываем activeParkingContainer
            vb.activeParkingContainer.visibility = View.GONE

            // Возвращаемся к минимальному виду (placeholder/номер парковки)
            vb.tvParkingNumber.visibility = View.GONE
            vb.tvParkingPlaceholder.visibility = View.VISIBLE

            // После выезда возвращаем возможность кликать по полигону
            isParkingSelected = false
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Запуск UI‐таймера в activeParkingContainer (обновляем каждую секунду) */
    private fun startTimer() {
        timerJob?.cancel()
        timerJob = CoroutineScope(Dispatchers.Main).launch {
            while (isActive && isUserParked) {
                val now = System.currentTimeMillis()
                val elapsed = now - parkingStartTime
                val totalSec = elapsed / 1000
                val hh = totalSec / 3600
                val mm = (totalSec % 3600) / 60
                val ss = totalSec % 60
                val timeStr = String.format("%02d:%02d:%02d", hh, mm, ss)
                vb.tvTimer.text = timeStr
                delay(1000)
            }
        }
    }

    /** Остановка UI‐таймера */
    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Отправка уведомления с длинным текстом */
    private fun sendMultilineNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "Нет разрешения POST_NOTIFICATIONS, уведомление не отправлено")
                return
            }
        }

        val style = NotificationCompat.BigTextStyle().bigText(body)
        val notification = NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setStyle(style)
            .setAutoCancel(true)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        Log.d(TAG, "NotificationManager.notify вызвано")
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** Загрузка баланса и машины пользователя */
    private fun displayBalanceAndCar() {
        val sp = getSharedPreferences("user", MODE_PRIVATE)
        val phone = sp.getString("phone", null) ?: run {
            startActivity(Intent(this, PhoneInputActivity::class.java))
            finish()
            return
        }

        // --- Баланс
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resp = ApiClient.service.getProfile(phone)
                if (resp.isSuccessful && resp.body() != null) {
                    val bal = resp.body()!!.balance_rub
                    runOnUiThread {
                        vb.tvBalance.text = "$bal ₽"
                        Log.d(TAG, "displayBalanceAndCar: баланс = $bal ₽")
                    }
                } else {
                    runOnUiThread {
                        vb.tvBalance.text = "0 ₽"
                        Log.w(TAG, "displayBalanceAndCar: ответ профиля не успешен")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "displayBalanceAndCar (баланс) ошибка: ${e.message}")
                runOnUiThread { vb.tvBalance.text = "0 ₽" }
            }
        }

        // --- Машины (после установки userPlate запускаем «глобальный» polling)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resp = ApiClient.service.getCars(phone)
                if (resp.isSuccessful && resp.body() != null) {
                    val carsList = resp.body()!!.cars
                    runOnUiThread {
                        if (carsList.isEmpty()) {
                            vb.tvCarPlaceholder.visibility = View.VISIBLE
                            vb.tvCarNumber.visibility = View.GONE
                            userPlate = null
                            Log.d(TAG, "displayBalanceAndCar: carsList пустой, userPlate = null")
                        } else {
                            vb.tvCarPlaceholder.visibility = View.GONE
                            vb.tvCarNumber.visibility = View.VISIBLE
                            vb.tvCarNumber.text = carsList[0]
                            userPlate = carsList[0]
                            Log.d(TAG, "displayBalanceAndCar: userPlate установлено = $userPlate")

                            // Запускаем «глобальный» polling
                            startGlobalPolling()
                        }
                    }
                } else {
                    runOnUiThread {
                        vb.tvCarPlaceholder.visibility = View.VISIBLE
                        vb.tvCarNumber.visibility = View.GONE
                        userPlate = null
                        Log.w(TAG, "displayBalanceAndCar: ответ cars не успешен")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "displayBalanceAndCar (машина) ошибка: ${e.message}")
                runOnUiThread {
                    vb.tvCarPlaceholder.visibility = View.VISIBLE
                    vb.tvCarNumber.visibility = View.GONE
                    userPlate = null
                }
            }
        }

        vb.tvParkingPlaceholder.visibility = View.VISIBLE
        vb.tvParkingNumber.visibility = View.GONE
    }

    // ────────────────────────────────────────────────────────────────────────────
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_ADD_CAR && resultCode == RESULT_OK) {
            displayCarOnly()
        }
    }

    private fun displayCarOnly() {
        val sp = getSharedPreferences("user", MODE_PRIVATE)
        val phone = sp.getString("phone", null) ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resp = ApiClient.service.getCars(phone)
                if (resp.isSuccessful && resp.body() != null) {
                    val carsList = resp.body()!!.cars
                    runOnUiThread {
                        if (carsList.isEmpty()) {
                            vb.tvCarPlaceholder.visibility = View.VISIBLE
                            vb.tvCarNumber.visibility = View.GONE
                            userPlate = null
                        } else {
                            vb.tvCarPlaceholder.visibility = View.GONE
                            vb.tvCarNumber.visibility = View.VISIBLE
                            vb.tvCarNumber.text = carsList[0]
                            userPlate = carsList[0]
                            Log.d(TAG, "displayCarOnly: userPlate обновлено = $userPlate")
                            startGlobalPolling()
                        }
                    }
                } else {
                    runOnUiThread {
                        vb.tvCarPlaceholder.visibility = View.VISIBLE
                        vb.tvCarNumber.visibility = View.GONE
                        userPlate = null
                        Log.w(TAG, "displayCarOnly: ответ cars не успешен")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "displayCarOnly (ошибка): ${e.message}")
                runOnUiThread {
                    vb.tvCarPlaceholder.visibility = View.VISIBLE
                    vb.tvCarNumber.visibility = View.GONE
                    userPlate = null
                }
            }
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_POST_NOTIFICATIONS) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Разрешение на уведомления получено", Toast.LENGTH_SHORT).show()
                Log.d(TAG, "onRequestPermissionsResult: разрешение POST_NOTIFICATIONS получено")
            } else {
                Toast.makeText(
                    this,
                    "Без разрешения уведомления не будут приходить",
                    Toast.LENGTH_LONG
                ).show()
                Log.w(TAG, "onRequestPermissionsResult: разрешение POST_NOTIFICATIONS ОТКАЗАНО")
            }
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    private fun refreshBalanceFromServer() {
        val sp = getSharedPreferences("user", MODE_PRIVATE)
        val phone = sp.getString("phone", null) ?: return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resp = ApiClient.service.getProfile(phone)
                if (resp.isSuccessful && resp.body() != null) {
                    val bal = resp.body()!!.balance_rub
                    runOnUiThread { vb.tvBalance.text = "$bal ₽" }
                }
            } catch (e: Exception) {
                Log.e(TAG, "refreshBalanceFromServer: ошибка: ${e.message}")
                e.printStackTrace()
            }
        }
    }

    // ────────────────────────────────────────────────────────────────────────────
    override fun onStart() {
        super.onStart()
        MapKitFactory.getInstance().onStart()
        mapView.onStart()
        Log.d(TAG, "onStart: MapKit запущен")
    }

    override fun onStop() {
        mapView.onStop()
        MapKitFactory.getInstance().onStop()
        super.onStop()
        Log.d(TAG, "onStop: MapKit остановлен")
    }

    // ────────────────────────────────────────────────────────────────────────────
    /** При старте, если в SharedPreferences есть активная парковка, восстанавливаем её */
    private fun restoreActiveParkingIfNeeded() {
        val wasParked = prefs.getBoolean(KEY_IS_PARKED, false)
        if (wasParked) {
            // Получаем сохранённые стартовое время и цену
            val savedStart = prefs.getLong(KEY_START_TIME, -1L)
            val savedPrice = prefs.getInt(KEY_PRICE, -1)
            if (savedStart != -1L && savedPrice != -1) {
                isUserParked = true
                parkingStartTime = savedStart
                parkingPrice = savedPrice

                // Подсветим полигон зелёным
                parkingPolygon?.fillColor = green
                selectedPolygon = parkingPolygon
                isParkingSelected = true

                // Настроим нижний оверлей
                vb.tvParkingPlaceholder.visibility = View.GONE
                vb.tvParkingNumber.visibility = View.VISIBLE
                vb.tvParkingNumber.text = PARKING_ID

                vb.parkingDetailsContainer.visibility = View.GONE
                vb.activeParkingContainer.visibility = View.VISIBLE
                vb.tvActivePrice.text = "Цена: $parkingPrice ₽/ч"

                // Запускаем UI‐таймер без повторного уведомления о заезде
                startTimer()
                Log.d(TAG, "restoreActiveParkingIfNeeded: восстановлен таймер")
            }
        }
    }
}
