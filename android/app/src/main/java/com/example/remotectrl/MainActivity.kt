package com.example.remotectrl

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.remotectrl.pairing.HostPairingActivity
import com.example.remotectrl.pairing.ViewerConnectActivity
import com.example.remotectrl.databinding.ActivityMainBinding

/**
 * 应用入口。
 * "共享本机屏幕" -> 本设备将被对方查看/控制 (HostPairingActivity)
 * "控制另一台设备" -> 本设备将查看/控制对方 (ViewerConnectActivity)
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnShareScreen.setOnClickListener {
            startActivity(Intent(this, HostPairingActivity::class.java))
        }

        binding.btnControlOther.setOnClickListener {
            startActivity(Intent(this, ViewerConnectActivity::class.java))
        }
    }
}
