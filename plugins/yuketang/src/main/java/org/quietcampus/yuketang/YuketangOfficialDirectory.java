package org.quietcampus.yuketang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;

/** Parses the three fixed official GET responses in memory only; no recursive field discovery. */
final class YuketangOfficialDirectory {
    record Course(String classroomId, String courseName, String className,
                  String universityId, String platformId, String agentId) {
        Course(String classroomId, String courseName, String className) {
            this(classroomId, courseName, className, "", "", "");
        }
    }

    record Snapshot(String userId, String name, String school, List<Course> courses) {
        Snapshot {
            courses = List.copyOf(courses);
        }
    }

    private YuketangOfficialDirectory() {
    }

    static Snapshot merge(String userMetaJson, String userInfoJson, String courseListJson)
            throws InputFailure {
        JsonObject metaRoot = WireJson.object(userMetaJson);
        JsonObject metaData = WireJson.objectElement(metaRoot.get("data"));
        JsonObject profile = WireJson.objectElement(metaData.get("user_profile"));
        String metaUserId = scalar(profile, "user_id");
        String metaName = scalarString(profile, "name");
        String school = scalarString(profile, "school");
        if (metaUserId == null || metaName == null || school == null) {
            throw WireJson.invalid();
        }
        metaUserId = YuketangLiveParser.opaqueKey(metaUserId);
        metaName = YuketangLiveParser.visibleText(metaName, 256);
        school = YuketangLiveParser.visibleText(school, 256);

        JsonObject infoRoot = WireJson.object(userInfoJson);
        JsonArray infoData = WireJson.array(infoRoot, "data");
        if (infoData.size() != 1) {
            throw WireJson.invalid();
        }
        JsonObject info = WireJson.objectElement(infoData.get(0));
        String infoUserId = scalar(info, "user_id");
        String infoName = scalarString(info, "name");
        if (infoUserId == null || infoName == null
                || !metaUserId.equals(YuketangLiveParser.opaqueKey(infoUserId))
                || !metaName.equals(YuketangLiveParser.visibleText(infoName, 256))) {
            throw WireJson.invalid();
        }

        JsonObject courseRoot = WireJson.object(courseListJson);
        JsonObject data = WireJson.objectElement(courseRoot.get("data"));
        JsonArray list = WireJson.array(data, "list");
        List<Course> courses = new ArrayList<>();
        for (JsonElement element : list) {
            JsonObject item = WireJson.objectElement(element);
            String classroomId = scalar(item, "classroom_id");
            String className = scalarString(item, "name");
            JsonObject course = WireJson.objectElement(item.get("course"));
            String courseName = scalarString(course, "name");
            if (classroomId == null || className == null || courseName == null) {
                throw WireJson.invalid();
            }
            String university = scalar(course, "university_id");
            String platform = scalar(course, "platform");
            String agent = scalar(item, "agent_id");
            university = university == null ? "" : YuketangLiveParser.opaqueKey(university);
            platform = platform == null
                    ? (university.matches("[0-9]+") ? "3" : "")
                    : YuketangLiveParser.opaqueKey(platform);
            agent = agent == null ? "" : YuketangLiveParser.opaqueKey(agent);
            courses.add(new Course(YuketangLiveParser.opaqueKey(classroomId),
                    YuketangLiveParser.visibleText(courseName, 256),
                    YuketangLiveParser.visibleText(className, 256),
                    university, platform, agent));
        }
        return new Snapshot(metaUserId, metaName, school, courses);
    }

    static Course officialTarget(Snapshot snapshot, String courseName, String className)
            throws InputFailure {
        String expectedCourse = YuketangLiveParser.visibleText(courseName, 256);
        String expectedClass = YuketangLiveParser.visibleText(className, 256);
        Course matched = null;
        for (Course course : snapshot.courses()) {
            if (course.courseName().equals(expectedCourse)
                    && course.className().equals(expectedClass)) {
                if (matched != null) {
                    throw WireJson.invalid();
                }
                matched = course;
            }
        }
        if (matched == null) {
            throw WireJson.invalid();
        }
        return matched;
    }

    private static String scalar(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        var primitive = element.getAsJsonPrimitive();
        if (!primitive.isString() && !primitive.isNumber()) {
            return null;
        }
        return primitive.getAsString();
    }

    private static String scalarString(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            return null;
        }
        return element.getAsString();
    }
}
