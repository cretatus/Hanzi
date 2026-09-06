package ru.kuzmin.hanzi.training

/** Source of time for scheduling. Production uses [SystemTrainingClock]; tests can advance it instantly. */
fun interface TrainingClock {
    fun nowMillis(): Long
}

object SystemTrainingClock : TrainingClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

/** Mutable clock used only by simulations and automated tests. */
class MutableTrainingClock(initialMillis: Long = 0L) : TrainingClock {
    private var currentMillis = initialMillis

    override fun nowMillis(): Long = currentMillis

    fun advanceBy(millis: Long) {
        require(millis >= 0) { "Time cannot move backwards" }
        currentMillis += millis
    }

    fun moveTo(millis: Long) {
        require(millis >= currentMillis) { "Time cannot move backwards" }
        currentMillis = millis
    }
}

/** Lets instrumentation tests opt into virtual time without changing production behaviour. */
class SwitchableTrainingClock : TrainingClock {
    private var virtualClock: MutableTrainingClock? = null

    override fun nowMillis(): Long = virtualClock?.nowMillis() ?: SystemTrainingClock.nowMillis()

    fun useVirtualTime(startMillis: Long) {
        virtualClock = MutableTrainingClock(startMillis)
    }

    fun advanceVirtualTimeBy(millis: Long) {
        checkNotNull(virtualClock) { "Virtual time is not enabled" }.advanceBy(millis)
    }
}
