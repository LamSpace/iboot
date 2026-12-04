/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.iboot.ai.domain.skill;

/**
 * 技能外部标识工具。
 *
 * <p>对外标识带来源前缀，避免不同来源的同名技能互相遮蔽：内置为 {@code builtin.<key>}，
 * 全局为 {@code global.<id>}，私有为 {@code user.<ownerId>.<id>}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class SkillIds {

    /**
     * 内置技能前缀。
     */
    public static final String BUILTIN_PREFIX = "builtin.";

    /**
     * 全局技能前缀。
     */
    public static final String GLOBAL_PREFIX = "global.";

    /**
     * 私有技能前缀。
     */
    public static final String USER_PREFIX = "user.";

    private SkillIds() {
        // 工具类，禁止实例化
    }

    /**
     * 生成内置技能标识。
     *
     * @param key 内置技能目录名
     * @return 带 {@code builtin.} 前缀的标识
     */
    public static String builtin(String key) {
        return BUILTIN_PREFIX + key;
    }

    /**
     * 生成全局技能标识。
     *
     * @param id 数据库主键
     * @return 带 {@code global.} 前缀的标识
     */
    public static String global(long id) {
        return GLOBAL_PREFIX + id;
    }

    /**
     * 生成私有技能标识。
     *
     * @param ownerId 所有者用户 ID
     * @param id      数据库主键
     * @return 带所有者信息的私有标识
     */
    public static String privateSkill(long ownerId, long id) {
        return USER_PREFIX + ownerId + "." + id;
    }

    /**
     * 判断标识是否指向内置技能。
     *
     * @param skillId 技能标识
     * @return 内置技能返回 {@code true}
     */
    public static boolean isBuiltin(String skillId) {
        return skillId != null && skillId.startsWith(BUILTIN_PREFIX);
    }

    /**
     * 判断标识是否指向全局技能。
     *
     * @param skillId 技能标识
     * @return 全局技能返回 {@code true}
     */
    public static boolean isGlobal(String skillId) {
        return skillId != null && skillId.startsWith(GLOBAL_PREFIX);
    }

    /**
     * 判断标识是否指向私有技能。
     *
     * @param skillId 技能标识
     * @return 私有技能返回 {@code true}
     */
    public static boolean isPrivate(String skillId) {
        return skillId != null && skillId.startsWith(USER_PREFIX);
    }
}
