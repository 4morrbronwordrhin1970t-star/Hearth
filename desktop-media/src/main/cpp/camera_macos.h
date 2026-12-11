#pragma once
#import <AVFoundation/AVFoundation.h>
#import <Foundation/Foundation.h>
#include <stdexcept>

// Only the explicit photograph command enters this code, and the capture session is
// stopped before the helper returns. The OS camera permission prompt remains authoritative.
@interface HearthPhotoDelegate : NSObject<AVCapturePhotoCaptureDelegate>
@property(nonatomic,strong) NSData* data;
@property(nonatomic,strong) NSError* failure;
@property(nonatomic,strong) dispatch_semaphore_t completed;
@end
@implementation HearthPhotoDelegate
- (void)captureOutput:(AVCapturePhotoOutput*)output didFinishProcessingPhoto:(AVCapturePhoto*)photo error:(NSError*)error {
    self.failure=error;
    if(!error)self.data=[photo fileDataRepresentation];
    dispatch_semaphore_signal(self.completed);
}
@end

static void capture_camera_photo(const char* destination) {
    AVAuthorizationStatus status=[AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeVideo];
    if(status==AVAuthorizationStatusNotDetermined){
        dispatch_semaphore_t decision=dispatch_semaphore_create(0);
        __block BOOL granted=NO;
        [AVCaptureDevice requestAccessForMediaType:AVMediaTypeVideo completionHandler:^(BOOL allowed){
            granted=allowed;dispatch_semaphore_signal(decision);
        }];
        if(dispatch_semaphore_wait(decision,dispatch_time(DISPATCH_TIME_NOW,60LL*NSEC_PER_SEC))!=0 || !granted)
            throw std::runtime_error("Camera permission was not granted");
    }else if(status!=AVAuthorizationStatusAuthorized)throw std::runtime_error("Allow camera access in macOS Privacy & Security settings");
    AVCaptureDevice* device=[AVCaptureDevice defaultDeviceWithMediaType:AVMediaTypeVideo];
    if(!device)throw std::runtime_error("No camera is connected");
    NSError* error=nil;
    AVCaptureDeviceInput* input=[AVCaptureDeviceInput deviceInputWithDevice:device error:&error];
    if(!input)throw std::runtime_error(error.localizedDescription.UTF8String ?: "Cannot open the camera");
    AVCaptureSession* session=[[AVCaptureSession alloc]init];
    AVCapturePhotoOutput* output=[[AVCapturePhotoOutput alloc]init];
    if(![session canAddInput:input] || ![session canAddOutput:output])throw std::runtime_error("Camera does not support photographs");
    [session beginConfiguration];
    if([session canSetSessionPreset:AVCaptureSessionPresetPhoto])session.sessionPreset=AVCaptureSessionPresetPhoto;
    [session addInput:input];[session addOutput:output];[session commitConfiguration];
    HearthPhotoDelegate* delegate=[[HearthPhotoDelegate alloc]init];
    delegate.completed=dispatch_semaphore_create(0);
    try{
        [session startRunning];
        if(!session.isRunning)throw std::runtime_error("Cannot start the camera");
        AVCapturePhotoSettings* settings=[AVCapturePhotoSettings photoSettingsWithFormat:@{AVVideoCodecKey:AVVideoCodecTypeJPEG}];
        [output capturePhotoWithSettings:settings delegate:delegate];
        if(dispatch_semaphore_wait(delegate.completed,dispatch_time(DISPATCH_TIME_NOW,20LL*NSEC_PER_SEC))!=0)
            throw std::runtime_error("Camera did not return a photograph");
        if(delegate.failure || !delegate.data.length || delegate.data.length>64ULL*1024*1024)
            throw std::runtime_error(delegate.failure.localizedDescription.UTF8String ?: "Invalid or oversized photograph");
        NSString* path=[NSString stringWithUTF8String:destination];
        if(!path || ![delegate.data writeToFile:path options:NSDataWritingAtomic error:&error])
            throw std::runtime_error(error.localizedDescription.UTF8String ?: "Cannot save photograph");
        [session stopRunning];
    }catch(...){[session stopRunning];throw;}
}
