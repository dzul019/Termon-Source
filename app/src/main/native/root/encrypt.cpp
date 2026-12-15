#include <unistd.h>
#include "../include/crypto.h"
#include <sstream>
#include <iomanip>
#include <ctime>
#include <cstring>
#include <cstdlib>
#include <random>

namespace crypto {

static const char BASE64_TABLE[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

std::string simpleXor(const std::string& input, char key) {
    std::string output;
    for(char c : input) {
        output += c ^ key;
    }
    return output;
}

std::string encryptString(const std::string& input) {
    unsigned char key = static_cast<unsigned char>(time(nullptr) % 256);
    std::string encrypted = simpleXor(input, static_cast<char>(key));
    std::stringstream ss;
    ss << std::hex << std::setfill('0') << std::setw(2) << static_cast<int>(key);
    ss << std::hex << std::setfill('0');
    for(unsigned char c : encrypted) {
        ss << std::setw(2) << (int)c;
    }
    return ss.str();
}

std::string decryptString(const std::string& input) {
    if (input.length() < 2 || (input.length() % 2) != 0) return "";
    int key = (int)strtol(input.substr(0, 2).c_str(), nullptr, 16);
    std::string raw;
    raw.reserve((input.length() - 2) / 2);
    for (size_t i = 2; i + 1 < input.length(); i += 2) {
        int byteVal = (int)strtol(input.substr(i, 2).c_str(), nullptr, 16);
        raw.push_back(static_cast<char>(byteVal));
    }
    return simpleXor(raw, static_cast<char>(key));
}

std::string hashDeviceId(const std::string& id) {
    unsigned int hash = 5381;
    for(char c : id) {
        hash = ((hash << 5) + hash) + c;
    }
    std::stringstream ss;
    ss << std::hex << hash;
    return ss.str();
}

std::string generateToken() {
    std::stringstream ss;
    ss << time(nullptr) << "thermald";
    unsigned int seed = (unsigned int)time(nullptr) ^ (unsigned int)getpid();
    ss << (rand_r(&seed) % 1000000);
    return hashDeviceId(ss.str());
}

}
