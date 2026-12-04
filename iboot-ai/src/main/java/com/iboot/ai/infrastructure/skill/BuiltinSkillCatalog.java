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

package com.iboot.ai.infrastructure.skill;

import com.iboot.ai.domain.skill.SkillDefinition;
import io.agentscope.core.skill.util.MarkdownSkillParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 内置技能目录。
 *
 * <p>启动时扫描 classpath 下 {@code skills/&lt;key&gt;/SKILL.md}，用 AgentScope 的
 * {@link MarkdownSkillParser} 解析 frontmatter，生成只读的内存清单。内置技能不提供修改接口，
 * 只能随版本发布；目录名作为 {@code builtin.<key>} 标识。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = "enabled", havingValue = "true")
public class BuiltinSkillCatalog {

    private static final Logger log = LoggerFactory.getLogger(BuiltinSkillCatalog.class);

    private static final String PATTERN = "classpath*:skills/*/SKILL.md";

    private final Map<String, SkillDefinition> skills;

    /**
     * 使用默认 classpath 解析器创建目录。
     */
    public BuiltinSkillCatalog() {
        this(new PathMatchingResourcePatternResolver());
    }

    /**
     * 使用指定解析器创建目录，便于测试替换。
     *
     * @param resolver 资源解析器
     */
    BuiltinSkillCatalog(ResourcePatternResolver resolver) {
        Map<String, SkillDefinition> loaded = new TreeMap<>();
        try {
            for (Resource resource : resolver.getResources(PATTERN)) {
                String key = keyOf(resource);
                SkillDefinition definition = parse(key, resource);
                if (loaded.putIfAbsent(definition.skillId(), definition) != null) {
                    log.warn("忽略重复的内置技能目录：{}", key);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("扫描内置技能失败", e);
        }
        this.skills = Map.copyOf(loaded);
    }

    /**
     * 返回全部内置技能，按标识排序。
     *
     * @return 不可变的内置技能列表
     */
    public List<SkillDefinition> list() {
        List<SkillDefinition> ordered = new ArrayList<>(skills.values());
        ordered.sort(Comparator.comparing(SkillDefinition::skillId));
        return List.copyOf(ordered);
    }

    /**
     * 按标识查找内置技能。
     *
     * @param skillId 技能标识
     * @return 内置技能，未命中时为空
     */
    public Optional<SkillDefinition> find(String skillId) {
        return Optional.ofNullable(skills.get(skillId));
    }

    private SkillDefinition parse(String key, Resource resource) throws IOException {
        String content;
        try (InputStream input = resource.getInputStream()) {
            content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        MarkdownSkillParser.ParsedMarkdown parsed = MarkdownSkillParser.parse(content);
        String name = text(parsed.getMetadata().get("name"));
        String description = text(parsed.getMetadata().get("description"));
        if (name == null || description == null) {
            throw new IllegalStateException("内置技能缺少 name 或 description：" + key);
        }
        return SkillDefinition.builtin(key, name, description, content);
    }

    private String keyOf(Resource resource) throws IOException {
        String filename = resource.getFilename();
        if (filename == null) {
            throw new IllegalStateException("无法识别内置技能资源：" + resource);
        }
        String parent = resource.getURI().toString();
        int marker = parent.lastIndexOf("/SKILL.md");
        String directory = marker < 0 ? "" : parent.substring(0, marker);
        String key = directory.substring(directory.lastIndexOf('/') + 1);
        if (key.isBlank()) {
            throw new IllegalStateException("无法识别内置技能目录：" + resource);
        }
        return key;
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }
}
