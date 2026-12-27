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

package com.iboot.monitor.interfaces.dto.export;

import com.iboot.monitor.common.annotation.ExcelColumn;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OnlineUserExportVO} 的导出列顺序与客户端类型字段测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class OnlineUserExportVOTest {

    /**
     * 客户端类型列位于用户名之后，后续列顺序顺延且保持连续唯一。
     */
    @Test
    void clientTypeColumnIsAfterUsernameAndOrdersAreStable() throws Exception {
        List<Field> fields = Arrays.stream(OnlineUserExportVO.class.getDeclaredFields())
                .filter(field -> field.isAnnotationPresent(ExcelColumn.class))
                .sorted(Comparator.comparingInt(field -> field.getAnnotation(ExcelColumn.class).order()))
                .toList();

        assertThat(fields).extracting(field -> field.getAnnotation(ExcelColumn.class).name())
                .containsExactly("用户ID", "用户名", "客户端类型", "昵称", "部门名称", "登录IP",
                        "浏览器", "操作系统", "登录时间", "角色");
        assertThat(fields).extracting(field -> field.getAnnotation(ExcelColumn.class).order())
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    /**
     * 构建器写入的客户端类型可被正常读取。
     */
    @Test
    void builderCarriesClientType() {
        OnlineUserExportVO vo = OnlineUserExportVO.builder()
                .userId(7L)
                .username("alice")
                .clientType("cli")
                .build();

        assertThat(vo.getClientType()).isEqualTo("cli");
    }
}
