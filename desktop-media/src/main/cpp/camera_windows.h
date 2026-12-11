#pragma once
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <wrl/client.h>
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <memory>
#include <stdexcept>
#include <vector>

// An explicitly requested still photograph, not a background capture or a media editor.
// The media helper process owns all COM objects; the caller bounds its lifetime.
static void capture_camera_photo(const wchar_t* output) {
    using Microsoft::WRL::ComPtr;
    ComPtr<IMFAttributes> attributes;
    check(MFCreateAttributes(&attributes, 1), "Cannot create camera attributes");
    check(attributes->SetGUID(MF_DEVSOURCE_ATTRIBUTE_SOURCE_TYPE,
        MF_DEVSOURCE_ATTRIBUTE_SOURCE_TYPE_VIDCAP_GUID), "Cannot select video capture devices");
    IMFActivate** devices = nullptr;
    UINT32 count = 0;
    check(MFEnumDeviceSources(attributes.Get(), &devices, &count), "Cannot enumerate cameras");
    struct Devices {
        IMFActivate** value; UINT32 count;
        ~Devices() { for (UINT32 i=0;i<count;++i) value[i]->Release(); CoTaskMemFree(value); }
    } owned{devices,count};
    if (!count) throw std::runtime_error("No camera is connected");
    ComPtr<IMFMediaSource> source;
    check(devices[0]->ActivateObject(IID_PPV_ARGS(&source)), "Cannot open the camera (check camera privacy permissions)");
    struct SourceOwner {
        IMFMediaSource* source;
        ~SourceOwner() { source->Shutdown(); }
    } sourceOwner{source.Get()};
    ComPtr<IMFAttributes> readerOptions;
    check(MFCreateAttributes(&readerOptions, 1), "Cannot configure camera reader");
    check(readerOptions->SetUINT32(MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING, TRUE), "Cannot configure camera conversion");
    ComPtr<IMFSourceReader> reader;
    check(MFCreateSourceReaderFromMediaSource(source.Get(),readerOptions.Get(),&reader), "Cannot read camera frames");
    check(reader->SetStreamSelection(MF_SOURCE_READER_ALL_STREAMS,FALSE),"Cannot select camera stream");
    check(reader->SetStreamSelection(MF_SOURCE_READER_FIRST_VIDEO_STREAM,TRUE),"No video stream");
    // Choose a bounded native resolution before requesting system RGB conversion.
    ComPtr<IMFMediaType> best;
    uint64_t bestArea=0;
    for (DWORD index=0;index<256;++index) {
        ComPtr<IMFMediaType> native;
        HRESULT status=reader->GetNativeMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM,index,&native);
        if(status==MF_E_NO_MORE_TYPES) break;
        check(status,"Cannot inspect camera formats");
        UINT32 width=0,height=0;
        if(SUCCEEDED(MFGetAttributeSize(native.Get(),MF_MT_FRAME_SIZE,&width,&height)) &&
            width>0 && height>0 && width<=2048 && height<=2048 &&
            static_cast<uint64_t>(width)*height>bestArea) {
            best=native;bestArea=static_cast<uint64_t>(width)*height;
        }
    }
    if(!best) throw std::runtime_error("Camera has no supported still-image resolution up to 2048 pixels");
    check(reader->SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM,nullptr,best.Get()),"Cannot select camera resolution");
    UINT32 width=0,height=0;
    check(MFGetAttributeSize(best.Get(),MF_MT_FRAME_SIZE,&width,&height),"Camera resolution missing");
    ComPtr<IMFMediaType> rgb;
    check(MFCreateMediaType(&rgb),"Cannot allocate camera conversion format");
    check(rgb->SetGUID(MF_MT_MAJOR_TYPE,MFMediaType_Video),"Cannot set video format");
    check(rgb->SetGUID(MF_MT_SUBTYPE,MFVideoFormat_RGB32),"Cannot set RGB format");
    check(MFSetAttributeSize(rgb.Get(),MF_MT_FRAME_SIZE,width,height),"Cannot set output dimensions");
    check(reader->SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM,nullptr,rgb.Get()),"Camera cannot provide RGB pixels");
    ComPtr<IMFMediaType> actual;
    check(reader->GetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM,&actual),"Cannot read negotiated camera format");
    check(MFGetAttributeSize(actual.Get(),MF_MT_FRAME_SIZE,&width,&height),"Cannot read frame dimensions");
    if(width==0 || height==0 || width>2048 || height>2048)throw std::runtime_error("Invalid camera dimensions");
    ComPtr<IMFSample> sample;
    for(int frame=0;frame<60;++frame){
        DWORD flags=0;sample.Reset();
        check(reader->ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM,0,nullptr,&flags,nullptr,&sample),"Camera capture failed");
        if(flags&(MF_SOURCE_READERF_ERROR|MF_SOURCE_READERF_ENDOFSTREAM|MF_SOURCE_READERF_CURRENTMEDIATYPECHANGED))
            throw std::runtime_error("Camera stream ended or changed format");
        if(sample && frame>=3)break;
    }
    if(!sample)throw std::runtime_error("Camera returned no photograph");
    ComPtr<IMFMediaBuffer> buffer;
    check(sample->ConvertToContiguousBuffer(&buffer),"Cannot access photograph");
    const uint32_t rowBytes=width*4;
    std::vector<BYTE> pixels(static_cast<size_t>(rowBytes)*height);
    // Lock2DSize reports the true top row, signed pitch, and buffer bounds.
    ComPtr<IMF2DBuffer2> twoD;
    if(SUCCEEDED(buffer.As(&twoD))){
        BYTE *top=nullptr,*begin=nullptr;LONG pitch=0;DWORD length=0;
        check(twoD->Lock2DSize(MF2DBuffer_LockFlags_Read,&top,&pitch,&begin,&length),"Cannot lock camera pixels");
        try{
            const intptr_t base=reinterpret_cast<intptr_t>(begin);
            for(UINT32 row=0;row<height;++row){
                const int64_t offset=reinterpret_cast<intptr_t>(top)-base+static_cast<int64_t>(row)*pitch;
                if(offset<0 || static_cast<uint64_t>(offset)+rowBytes>length)throw std::runtime_error("Camera row exceeds buffer bounds");
                std::copy_n(begin+offset,rowBytes,pixels.data()+static_cast<size_t>(row)*rowBytes);
            }
        }catch(...){twoD->Unlock2D();throw;}
        check(twoD->Unlock2D(),"Cannot unlock camera pixels");
    }else{
        LONG stride=0;UINT32 declared=0;
        if(SUCCEEDED(actual->GetUINT32(MF_MT_DEFAULT_STRIDE,&declared)))stride=static_cast<LONG>(declared);
        else check(MFGetStrideForBitmapInfoHeader(MFVideoFormat_RGB32.Data1,width,&stride),"Cannot determine camera stride");
        BYTE* begin=nullptr;DWORD length=0;
        check(buffer->Lock(&begin,nullptr,&length),"Cannot lock camera buffer");
        try{
            const uint64_t pitch=stride<0?-static_cast<int64_t>(stride):stride;
            if(pitch<rowBytes || pitch*height>length)throw std::runtime_error("Incomplete camera buffer");
            for(UINT32 row=0;row<height;++row){
                const UINT32 physical=stride<0?height-1-row:row;
                std::copy_n(begin+physical*pitch,rowBytes,pixels.data()+static_cast<size_t>(row)*rowBytes);
            }
        }catch(...){buffer->Unlock();throw;}
        check(buffer->Unlock(),"Cannot unlock camera buffer");
    }
    // Standard uncompressed top-down BMP, decoded by the same bounded image import as files.
    BITMAPFILEHEADER fileHeader{};
    BITMAPINFOHEADER imageHeader{};
    fileHeader.bfType=0x4d42;fileHeader.bfOffBits=sizeof(fileHeader)+sizeof(imageHeader);
    fileHeader.bfSize=fileHeader.bfOffBits+static_cast<DWORD>(pixels.size());
    imageHeader.biSize=sizeof(imageHeader);imageHeader.biWidth=width;imageHeader.biHeight=-static_cast<LONG>(height);
    imageHeader.biPlanes=1;imageHeader.biBitCount=32;imageHeader.biCompression=BI_RGB;
    imageHeader.biSizeImage=static_cast<DWORD>(pixels.size());
    FILE* raw=nullptr;_wfopen_s(&raw,output,L"wb");
    if(!raw)throw std::runtime_error("Cannot write camera photograph");
    std::unique_ptr<FILE,decltype(&std::fclose)> file(raw,&std::fclose);
    if(std::fwrite(&fileHeader,sizeof(fileHeader),1,raw)!=1 ||
       std::fwrite(&imageHeader,sizeof(imageHeader),1,raw)!=1 ||
       std::fwrite(pixels.data(),1,pixels.size(),raw)!=pixels.size() || std::fflush(raw)!=0)
        throw std::runtime_error("Cannot save complete camera photograph");
}
