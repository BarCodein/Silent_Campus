package org.quietcampus.api;

/** ServiceLoader 入口。实现一个或多个独立能力，构造时不得开始联网。 */
public interface CampusPlugin {
    int API_MAJOR = 1;

    String id();

    /** 由插件明确声明编译时目标主版本。 */
    int apiMajor();

    Origin origin();

    enum Origin { DEMO, LIVE }
}
