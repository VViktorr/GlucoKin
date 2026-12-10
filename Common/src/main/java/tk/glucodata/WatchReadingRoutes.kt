package tk.glucodata

/** Recent transport observations for the watch UI. Historical records can lack this information. */
internal object WatchReadingRoutes {
    enum class Route { LOCAL, PHONE }
    private val routes = object : LinkedHashMap<Pair<String, Long>, Route>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Long>, Route>?) = size > 4096
    }

    @Synchronized fun local(serial: String?, time: Long) {
        if (!serial.isNullOrBlank() && time > 0) routes[serial to time / 1000] = Route.LOCAL
    }

    @Synchronized fun phone(serial: String, times: LongArray, count: Int) {
        for (index in 0 until count) routes.putIfAbsent(serial to times[index] / 1000, Route.PHONE)
    }

    @Synchronized fun find(serial: String?, time: Long): Route? =
        serial?.let { routes[it to time / 1000] }
}
