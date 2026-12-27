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

package io.github.rawvoid.protovia.bench.model.synthetic;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.rawvoid.protovia.annotation.ProtoField;
import io.github.rawvoid.protovia.annotation.ProtoMessage;

import java.util.Map;

/**
 * Synthetic sparse document model for default-omitting JSON benchmarks.
 * Unset reference fields intentionally remain {@code null} for cross-engine parity.
 *
 * @author Rawvoid
 */
@ProtoMessage
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
public class DocumentPayload {

    @ProtoField(number = 1)
    public String str01;

    @ProtoField(number = 2)
    public String str02;

    @ProtoField(number = 3)
    public String str03;

    @ProtoField(number = 4)
    public String str04;

    @ProtoField(number = 5)
    public String str05;

    @ProtoField(number = 6)
    public String str06;

    @ProtoField(number = 7)
    public String str07;

    @ProtoField(number = 8)
    public String str08;

    @ProtoField(number = 9)
    public String str09;

    @ProtoField(number = 10)
    public String str10;

    @ProtoField(number = 11)
    public String str11;

    @ProtoField(number = 12)
    public String str12;

    @ProtoField(number = 13)
    public String str13;

    @ProtoField(number = 14)
    public String str14;

    @ProtoField(number = 15)
    public String str15;

    @ProtoField(number = 16)
    public String str16;

    @ProtoField(number = 17)
    public int int01;

    @ProtoField(number = 18)
    public int int02;

    @ProtoField(number = 19)
    public int int03;

    @ProtoField(number = 20)
    public int int04;

    @ProtoField(number = 21)
    public int int05;

    @ProtoField(number = 22)
    public int int06;

    @ProtoField(number = 23)
    public int int07;

    @ProtoField(number = 24)
    public int int08;

    @ProtoField(number = 25)
    public double dbl01;

    @ProtoField(number = 26)
    public double dbl02;

    @ProtoField(number = 27)
    public double dbl03;

    @ProtoField(number = 28)
    public double dbl04;

    @ProtoField(number = 29)
    public double dbl05;

    @ProtoField(number = 30)
    public double dbl06;

    @ProtoField(number = 31)
    public double dbl07;

    @ProtoField(number = 32)
    public double dbl08;

    @ProtoField(number = 33)
    public boolean flag01;

    @ProtoField(number = 34)
    public boolean flag02;

    @ProtoField(number = 35)
    public boolean flag03;

    @ProtoField(number = 36)
    public boolean flag04;

    @ProtoField(number = 37)
    public Map<String, String> map01;

    @ProtoField(number = 38)
    public Map<String, String> map02;

    @ProtoField(number = 39)
    public Map<String, String> map03;

    @ProtoField(number = 40)
    public Map<String, String> map04;

    public DocumentPayload() {
    }

    public String getStr01() {
        return str01;
    }

    public void setStr01(String str01) {
        this.str01 = str01;
    }

    public String getStr02() {
        return str02;
    }

    public void setStr02(String str02) {
        this.str02 = str02;
    }

    public String getStr03() {
        return str03;
    }

    public void setStr03(String str03) {
        this.str03 = str03;
    }

    public String getStr04() {
        return str04;
    }

    public void setStr04(String str04) {
        this.str04 = str04;
    }

    public String getStr05() {
        return str05;
    }

    public void setStr05(String str05) {
        this.str05 = str05;
    }

    public String getStr06() {
        return str06;
    }

    public void setStr06(String str06) {
        this.str06 = str06;
    }

    public String getStr07() {
        return str07;
    }

    public void setStr07(String str07) {
        this.str07 = str07;
    }

    public String getStr08() {
        return str08;
    }

    public void setStr08(String str08) {
        this.str08 = str08;
    }

    public String getStr09() {
        return str09;
    }

    public void setStr09(String str09) {
        this.str09 = str09;
    }

    public String getStr10() {
        return str10;
    }

    public void setStr10(String str10) {
        this.str10 = str10;
    }

    public String getStr11() {
        return str11;
    }

    public void setStr11(String str11) {
        this.str11 = str11;
    }

    public String getStr12() {
        return str12;
    }

    public void setStr12(String str12) {
        this.str12 = str12;
    }

    public String getStr13() {
        return str13;
    }

    public void setStr13(String str13) {
        this.str13 = str13;
    }

    public String getStr14() {
        return str14;
    }

    public void setStr14(String str14) {
        this.str14 = str14;
    }

    public String getStr15() {
        return str15;
    }

    public void setStr15(String str15) {
        this.str15 = str15;
    }

    public String getStr16() {
        return str16;
    }

    public void setStr16(String str16) {
        this.str16 = str16;
    }

    public int getInt01() {
        return int01;
    }

    public void setInt01(int int01) {
        this.int01 = int01;
    }

    public int getInt02() {
        return int02;
    }

    public void setInt02(int int02) {
        this.int02 = int02;
    }

    public int getInt03() {
        return int03;
    }

    public void setInt03(int int03) {
        this.int03 = int03;
    }

    public int getInt04() {
        return int04;
    }

    public void setInt04(int int04) {
        this.int04 = int04;
    }

    public int getInt05() {
        return int05;
    }

    public void setInt05(int int05) {
        this.int05 = int05;
    }

    public int getInt06() {
        return int06;
    }

    public void setInt06(int int06) {
        this.int06 = int06;
    }

    public int getInt07() {
        return int07;
    }

    public void setInt07(int int07) {
        this.int07 = int07;
    }

    public int getInt08() {
        return int08;
    }

    public void setInt08(int int08) {
        this.int08 = int08;
    }

    public double getDbl01() {
        return dbl01;
    }

    public void setDbl01(double dbl01) {
        this.dbl01 = dbl01;
    }

    public double getDbl02() {
        return dbl02;
    }

    public void setDbl02(double dbl02) {
        this.dbl02 = dbl02;
    }

    public double getDbl03() {
        return dbl03;
    }

    public void setDbl03(double dbl03) {
        this.dbl03 = dbl03;
    }

    public double getDbl04() {
        return dbl04;
    }

    public void setDbl04(double dbl04) {
        this.dbl04 = dbl04;
    }

    public double getDbl05() {
        return dbl05;
    }

    public void setDbl05(double dbl05) {
        this.dbl05 = dbl05;
    }

    public double getDbl06() {
        return dbl06;
    }

    public void setDbl06(double dbl06) {
        this.dbl06 = dbl06;
    }

    public double getDbl07() {
        return dbl07;
    }

    public void setDbl07(double dbl07) {
        this.dbl07 = dbl07;
    }

    public double getDbl08() {
        return dbl08;
    }

    public void setDbl08(double dbl08) {
        this.dbl08 = dbl08;
    }

    public boolean isFlag01() {
        return flag01;
    }

    public void setFlag01(boolean flag01) {
        this.flag01 = flag01;
    }

    public boolean isFlag02() {
        return flag02;
    }

    public void setFlag02(boolean flag02) {
        this.flag02 = flag02;
    }

    public boolean isFlag03() {
        return flag03;
    }

    public void setFlag03(boolean flag03) {
        this.flag03 = flag03;
    }

    public boolean isFlag04() {
        return flag04;
    }

    public void setFlag04(boolean flag04) {
        this.flag04 = flag04;
    }

    public Map<String, String> getMap01() {
        return map01;
    }

    public void setMap01(Map<String, String> map01) {
        this.map01 = map01;
    }

    public Map<String, String> getMap02() {
        return map02;
    }

    public void setMap02(Map<String, String> map02) {
        this.map02 = map02;
    }

    public Map<String, String> getMap03() {
        return map03;
    }

    public void setMap03(Map<String, String> map03) {
        this.map03 = map03;
    }

    public Map<String, String> getMap04() {
        return map04;
    }

    public void setMap04(Map<String, String> map04) {
        this.map04 = map04;
    }
}
