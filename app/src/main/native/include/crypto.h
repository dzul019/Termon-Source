#ifndef CRYPTO_H
#define CRYPTO_H

#include <string>

namespace crypto {

std::string encryptString(const std::string& input);
std::string decryptString(const std::string& input);
std::string hashDeviceId(const std::string& id);
std::string generateToken();

}

#endif
