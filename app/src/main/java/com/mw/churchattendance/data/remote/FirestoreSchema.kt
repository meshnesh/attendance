package com.mw.churchattendance.data.remote

/**
 * Every collection and field name in one place, so a typo is a compile error rather than a
 * silently empty query.
 *
 * Firestore has no schema of its own — a collection exists only while something is in it — so
 * this file plus the model classes in `remote/model` *are* the schema. See SCHEMA.md for the
 * shape and the reasoning behind it.
 */
object FirestoreSchema {

    object Collections {
        const val STAFF = "staff"
        const val PARENTS = "parents"
        const val CHILDREN = "children"
        const val TAGS = "tags"
        const val TAG_ASSIGNMENTS = "tagAssignments"
        const val ATTENDANCE = "attendance"
        const val CLASSROOMS = "classrooms"
    }

    object Classroom {
        // No NAME field: a room's name is its document id, so it is never stored twice.
        const val SORT_ORDER = "sortOrder"
    }

    object Child {
        const val NAME = "name"
        const val PARENT_ID = "parentId"
        const val CHILD_CLASS = "childClass"
        const val CLASS_OVERRIDE = "classOverride"
        const val CLASS_SOURCE = "classSource"
        const val IS_CHECKED_IN = "checkedIn"
        const val LAST_CHECK_IN = "lastCheckIn"
        const val ACTIVE_WRISTBAND_ID = "activeWristbandId"
        const val ALLERGIES = "allergies"
        const val NOTES = "notes"
        const val DEMO = "demo"
        const val DOB = "dob"
        const val PARENT_NAME = "parentName"
        const val PARENT_PHONE = "parentPhone"

        /** Values [CLASS_SOURCE] may hold. Blank means a document older than the distinction. */
        const val SOURCE_AUTO = "auto"
        const val SOURCE_MANUAL = "manual"
    }

    object Tag {
        const val TAG_TYPE = "tagType"
        const val HELD_BY_PARENT_ID = "heldByParentId"
        const val HELD_BY_CHILD_ID = "heldByChildId"
        const val ASSIGNED_AT = "assignedAt"
        const val LAST_USED = "lastUsed"
        const val FIRST_SEEN = "firstSeen"
    }

    object Assignment {
        const val TAG_ID = "tagId"
        const val PARENT_ID = "parentId"
        const val CHILD_ID = "childId"
        const val RETURNED_AT = "returnedAt"
        const val ASSIGNED_AT = "assignedAt"
    }

    object Parent {
        const val NAME = "name"
        const val PHONE = "phone"
        const val DEMO = "demo"
        const val AUTHORISED_COLLECTORS = "authorisedCollectors"
        const val COLLECTION_NOTES = "collectionNotes"
    }

    object Attendance {
        const val CHILD_ID = "childId"
        const val SESSION_DATE = "sessionDate"
        const val CHECK_IN_TIME = "checkInTime"
        const val CHECK_OUT_TIME = "checkOutTime"
        const val CLASS_NAME = "className"
        const val COLLECTED_BY_NAME = "collectedByName"
        const val CLOSED_IN_BULK = "closedInBulk"
        const val CHECKED_OUT_BY_UID = "checkedOutByUid"
    }
}
