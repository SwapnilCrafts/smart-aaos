# CarAudioSystemApi reaches hidden CarAudioManager / CarVolumeGroupInfo
# methods by name through reflection. android.car is a platform library, never
# shrunk, so there is nothing of ours to keep here today. If the wrapper ever
# reflects on app classes, add -keep rules for them in this file.
