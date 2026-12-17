// 아주 작은 JSON — Supabase 문서(secretary_state.data)를 그대로 읽고 쓰기 위한 것.
//
//   · 서버 문서에는 우리가 모르는 영역(todos·memos·notes·ledger …)이 함께 들어 있다.
//     그래서 "아는 필드만 골라 다시 쓰기"가 아니라 **문서 전체를 그대로 들고 다니며**
//     events 영역만 갈아 끼운다. 그러려면 임의 모양의 JSON 을 손실 없이 보관해야 한다.
//   · 객체는 넣은 순서를 유지한다(사람이 로그·파일에서 읽을 때 원래 모양 그대로).
//   · Win32 에 기대지 않는다 — Linux 단위 테스트(tests/test_native.cpp)에서 그대로 검증한다.
#pragma once

#include <string>
#include <utility>
#include <vector>

namespace dc {

class Json {
   public:
    enum class Type { Null, Bool, Number, String, Array, Object };

    Json() = default;
    Json(bool v) : t_(Type::Bool), b_(v) {}
    Json(int v) : t_(Type::Number), n_(static_cast<double>(v)), integral_(true) {}
    Json(long long v) : t_(Type::Number), n_(static_cast<double>(v)), integral_(true) {}
    Json(double v) : t_(Type::Number), n_(v), integral_(false) {}
    Json(const char* v) : t_(Type::String), s_(v ? v : "") {}
    Json(const std::string& v) : t_(Type::String), s_(v) {}

    static Json Array() {
        Json j;
        j.t_ = Type::Array;
        return j;
    }
    static Json Object() {
        Json j;
        j.t_ = Type::Object;
        return j;
    }

    Type type() const { return t_; }
    bool isNull() const { return t_ == Type::Null; }
    bool isBool() const { return t_ == Type::Bool; }
    bool isNumber() const { return t_ == Type::Number; }
    bool isString() const { return t_ == Type::String; }
    bool isArray() const { return t_ == Type::Array; }
    bool isObject() const { return t_ == Type::Object; }

    bool asBool(bool fallback = false) const { return t_ == Type::Bool ? b_ : fallback; }
    double asNumber(double fallback = 0.0) const { return t_ == Type::Number ? n_ : fallback; }
    long long asInt(long long fallback = 0) const {
        return t_ == Type::Number ? static_cast<long long>(n_) : fallback;
    }
    // 문자열이 아니면 빈 문자열(편한 기본값)
    const std::string& asString() const {
        if (t_ == Type::String) return s_;
        return kEmpty();
    }

    // ── 배열 ─────────────────────────────────────────
    size_t size() const { return t_ == Type::Array ? arr_.size() : (t_ == Type::Object ? obj_.size() : 0); }
    Json& push(const Json& v) {
        if (t_ != Type::Array) {
            t_ = Type::Array;
            arr_.clear();
            obj_.clear();
        }
        arr_.push_back(v);
        return arr_.back();
    }
    const Json& at(size_t i) const {
        static const Json kNull;
        if (t_ != Type::Array || i >= arr_.size()) return kNull;
        return arr_[i];
    }
    Json& at(size_t i) {
        static Json kDummy;
        if (t_ != Type::Array || i >= arr_.size()) return kDummy;
        return arr_[i];
    }
    const std::vector<Json>& items() const { return arr_; }
    std::vector<Json>& itemsMutable() { return arr_; }

    // ── 객체 ─────────────────────────────────────────
    bool has(const std::string& key) const { return find(key) != nullptr; }
    const Json& operator[](const std::string& key) const {
        const Json* v = find(key);
        return v ? *v : kNullRef();
    }
    // 있는 값을 그대로 돌려주고, 없을 때만 빈 칸을 만든다(기존 값을 지우지 않는다).
    Json& operator[](const std::string& key) {
        if (t_ != Type::Object) {
            t_ = Type::Object;
            obj_.clear();
            arr_.clear();
        }
        for (auto& kv : obj_) {
            if (kv.first == key) return kv.second;
        }
        obj_.emplace_back(key, Json());
        return obj_.back().second;
    }
    const Json* find(const std::string& key) const {
        for (const auto& kv : obj_) {
            if (kv.first == key) return &kv.second;
        }
        return nullptr;
    }
    Json* find(const std::string& key) {
        for (auto& kv : obj_) {
            if (kv.first == key) return &kv.second;
        }
        return nullptr;
    }
    // 값을 넣는다(있으면 교체, 없으면 뒤에 추가).
    Json& set(const std::string& key, const Json& v) {
        if (t_ != Type::Object) {
            t_ = Type::Object;
            obj_.clear();
            arr_.clear();
        }
        for (auto& kv : obj_) {
            if (kv.first == key) {
                kv.second = v;
                return kv.second;
            }
        }
        obj_.emplace_back(key, v);
        return obj_.back().second;
    }
    void remove(const std::string& key) {
        for (size_t i = 0; i < obj_.size(); i++) {
            if (obj_[i].first == key) {
                obj_.erase(obj_.begin() + static_cast<long>(i));
                return;
            }
        }
    }
    const std::vector<std::pair<std::string, Json>>& members() const { return obj_; }

    // ── 문자열 변환 ──────────────────────────────────
    std::string dump() const;
    static Json Parse(const std::string& text, bool* ok = nullptr);
    static Json ParseFile(const std::string& utf8, bool* ok = nullptr) { return Parse(utf8, ok); }

   private:
    static const std::string& kEmpty() {
        static const std::string e;
        return e;
    }
    static const Json& kNullRef() {
        static const Json n;
        return n;
    }

    Type t_ = Type::Null;
    bool b_ = false;
    double n_ = 0.0;
    bool integral_ = true;
    std::string s_;
    std::vector<Json> arr_;
    std::vector<std::pair<std::string, Json>> obj_;
};

// UTF-8 문자열을 JSON 문자열 리터럴 안에 넣을 수 있게 바꾼다(따옴표는 붙이지 않는다).
std::string JsonEscape(const std::string& utf8);
// 접힌 문자열(예: "가\u0020나")이면 풀어 준다 — 파서가 이미 풀지만, 밖에서 만든 값에도 쓴다.
std::string JsonUnescape(const std::string& raw);

}  // namespace dc
