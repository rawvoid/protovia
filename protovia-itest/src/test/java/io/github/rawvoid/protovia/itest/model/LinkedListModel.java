/*
 * Copyright 2026 Rawvoid(https://github.com/rawvoid)
 *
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
 */

package io.github.rawvoid.protovia.itest.model;

import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.LinkedList;
import java.util.List;

/**
 * Integration model exercising non-{@code RandomAccess} {@link LinkedList} helpers and dispatch.
 *
 * @author Rawvoid
 */
@ProtoMessage
public class LinkedListModel {

    @ProtoField(number = 1)
    public LinkedList<String> linkedStrings;

    @ProtoField(number = 2)
    public LinkedList<Address> linkedAddresses;

    @ProtoField(number = 3)
    public LinkedList<Status> linkedStatuses;

    @ProtoField(number = 4)
    public List<String> polyStrings;

    @ProtoField(number = 5)
    public List<Address> polyAddresses;
}
