package com.formmirror.core.pose

/** 33 точки BlazePose в порядке индексов MediaPipe Pose Landmarker. */
enum class Landmark(val id: String) {
    NOSE("nose"),
    LEFT_EYE_INNER("left_eye_inner"), LEFT_EYE("left_eye"), LEFT_EYE_OUTER("left_eye_outer"),
    RIGHT_EYE_INNER("right_eye_inner"), RIGHT_EYE("right_eye"), RIGHT_EYE_OUTER("right_eye_outer"),
    LEFT_EAR("left_ear"), RIGHT_EAR("right_ear"),
    MOUTH_LEFT("mouth_left"), MOUTH_RIGHT("mouth_right"),
    LEFT_SHOULDER("left_shoulder"), RIGHT_SHOULDER("right_shoulder"),
    LEFT_ELBOW("left_elbow"), RIGHT_ELBOW("right_elbow"),
    LEFT_WRIST("left_wrist"), RIGHT_WRIST("right_wrist"),
    LEFT_PINKY("left_pinky"), RIGHT_PINKY("right_pinky"),
    LEFT_INDEX("left_index"), RIGHT_INDEX("right_index"),
    LEFT_THUMB("left_thumb"), RIGHT_THUMB("right_thumb"),
    LEFT_HIP("left_hip"), RIGHT_HIP("right_hip"),
    LEFT_KNEE("left_knee"), RIGHT_KNEE("right_knee"),
    LEFT_ANKLE("left_ankle"), RIGHT_ANKLE("right_ankle"),
    LEFT_HEEL("left_heel"), RIGHT_HEEL("right_heel"),
    LEFT_FOOT_INDEX("left_foot_index"), RIGHT_FOOT_INDEX("right_foot_index");

    val index: Int get() = ordinal

    companion object {
        const val COUNT = 33
        private val byId = entries.associateBy { it.id }

        fun byId(id: String): Landmark? = byId[id]

        /**
         * Разрешает имя точки. Имя без стороны ("knee") превращается в точку рабочей стороны
         * ("left_knee" или "right_knee"); явное имя ("left_knee") возвращается как есть.
         */
        fun resolve(name: String, side: Side): Landmark? =
            byId[name] ?: byId["${side.prefix}_$name"]

        /** Можно ли разрешить имя хотя бы для одной стороны. */
        fun isKnownName(name: String): Boolean =
            byId.containsKey(name) || byId.containsKey("left_$name")
    }
}

enum class Side(val prefix: String) { LEFT("left"), RIGHT("right") }
