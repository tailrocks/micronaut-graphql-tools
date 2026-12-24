/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.client.decimal;

import io.micronaut.graphql.tools.client.Upload;
import io.micronaut.serde.annotation.Serdeable;

import java.math.BigDecimal;

/**
 * The variables of an upload, with the codec of the scalar as the code generator writes them.
 *
 * @param price the price
 * @param file  the file
 */
@Serdeable
public record PriceVariables(@Serdeable.Serializable(using = DecimalStringCodec.class) BigDecimal price, Upload file) {
}
