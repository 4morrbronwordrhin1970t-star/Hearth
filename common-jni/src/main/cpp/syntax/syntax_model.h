// Hearth UDPipe adapter; upstream engine is separately attributed MPL-2.0.
#include "udpipe.h"
#include <memory>
#include <sstream>
#include <stdexcept>
#include <string>
namespace hearth::syntax {
inline std::string analyze(const std::string& path,const std::string& text) {
    using namespace ufal::udpipe;
    if(path.empty() || text.empty() || text.size()>4096 || path.find('\0')!=std::string::npos || text.find('\0')!=std::string::npos)
        throw std::invalid_argument("Invalid UDPipe input");
    std::unique_ptr<model> weights(model::load(path.c_str()));
    if(!weights)throw std::runtime_error("Cannot load UDPipe model");
    pipeline parser(weights.get(),"tokenize",pipeline::DEFAULT,pipeline::DEFAULT,"conllu");
    std::istringstream input(text);
    std::ostringstream output;
    std::string error;
    if(!parser.process(input,output,error))throw std::runtime_error("UDPipe: "+error);
    auto result=output.str();
    if(result.empty() || result.size()>128000)throw std::runtime_error("Invalid UDPipe result size");
    return result;
}
}

