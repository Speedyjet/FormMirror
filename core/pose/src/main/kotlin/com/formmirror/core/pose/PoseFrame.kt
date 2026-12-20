package com.formmirror.core.pose

/**
 * Один кадр позы от модели: 33 точки в нормализованных координатах кадра ([image], x/y в 0..1, y вниз)
 * и в метрах относительно таза ([world], y вниз). Массивы плоские: x, y, z подряд для каждой точки.
 *
 * Класс не зависит от Android и MediaPipe: адаптер платформы заполняет его из PoseLandmarkerResult.
 */
class PoseFrame(
    val timestampNs: Long,
    val image: FloatArray,
    val world: FloatArray,
    val visibility: FloatArray,
    val presence: FloatArray,
) {
    init {
        require(image.size == Landmark.COUNT * 3) { "image must have ${Landmark.COUNT * 3} values" }
        require(world.size == Landmark.COUNT * 3) { "world must have ${Landmark.COUNT * 3} values" }
        require(visibility.size == Landmark.COUNT) { "visibility must have ${Landmark.COUNT} values" }
        require(presence.size == Landmark.COUNT) { "presence must have ${Landmark.COUNT} values" }
    }

    val timestampMs: Long get() = timestampNs / 1_000_000

    fun point(lm: Landmark, space: Space): Vec3 {
        val a = if (space == Space.IMAGE) image else world
        val i = lm.index * 3
        return Vec3(a[i].toDouble(), a[i + 1].toDouble(), a[i + 2].toDouble())
    }

    fun visibility(lm: Landmark): Float = visibility[lm.index]

    fun copy(
        timestampNs: Long = this.timestampNs,
        image: FloatArray = this.image.copyOf(),
        world: FloatArray = this.world.copyOf(),
        visibility: FloatArray = this.visibility.copyOf(),
        presence: FloatArray = this.presence.copyOf(),
    ) = PoseFrame(timestampNs, image, world, visibility, presence)
}

enum class Space { IMAGE, WORLD }
